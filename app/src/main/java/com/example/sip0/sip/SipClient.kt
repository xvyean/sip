package com.example.sip0.sip

import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * SIP 客户端 —— 实现 REGISTER 注册与 INVITE/BYE 通话流程。
 *
 * 通过构造原始 UDP 与 MiniSipServer 交互，完成：
 *   1. 发送 REGISTER 请求，Digest 认证，KeepAlive
 *   2. 发起和接收 INVITE 通话，SDP 协商
 *   3. ACK/BYE 通话控制
 */
class SipClient(private val listener: Listener) {

    private val tag = "SipClient"

    /** 回调接口：注册成功 / 注册失败 */
    interface Listener {
        fun onRegistered(username: String, contact: String)
        fun onRegisterFailed(username: String, reason: String)
    }

    /** 回调接口：通话事件 */
    interface CallListener {
        fun onIncomingCall(callId: String, callerUri: String, callerDisplay: String, remoteSdp: SdpInfo?)
        fun onCallRinging(callId: String)
        fun onCallEstablished(callId: String, remoteSdp: SdpInfo?)
        fun onCallEnded(callId: String, reason: String)
        fun onCallFailed(callId: String, reason: String)
    }

    private data class CallDialog(
        val callId: String,
        val isOutgoing: Boolean,
        var localTag: String,
        var remoteTag: String? = null,
        var remoteUser: String,
        var localCseq: Int = 1,
        var localSdpBody: String? = null,
        var incomingVias: List<String> = emptyList(),
        var incomingFrom: String? = null,
        var incomingTo: String? = null,
        var incomingCseq: String? = null,
        var remoteContact: String? = null,
        var state: DState = DState.INIT,
        @Volatile var ackReceived: Boolean = false,
        @Volatile var inviteResponseReceived: Boolean = false
    ) {
        enum class DState { INIT, TRYING, RINGING, CONFIRMED, TERMINATED }
    }

    // ── 注册状态 ──────────────────────────────────────────
    private val registerFutures = ConcurrentHashMap<String, CompletableFuture<Boolean>>()

    private var localIp: String = "0.0.0.0"
    private var localSipPort: Int = 0
    private var serverIp: String = "10.129.46.75"
    private var serverPort: Int = 5060

    private var username: String? = null
    private var password: String? = null

    private var socket: DatagramSocket? = null
    private val running = AtomicBoolean(false)
    private val registered = AtomicBoolean(false)
    private val keepAliveRunning = AtomicBoolean(false)
    private var keepAliveThread: Thread? = null
    private var desiredExpiresSeconds: Int = 120
    private var registerCallId: String? = null
    private var registerCseq: Int = 1

    // ── 通话状态 ──────────────────────────────────────────
    private var callListener: CallListener? = null
    private val callDialogs = ConcurrentHashMap<String, CallDialog>()

    fun setCallListener(l: CallListener) { callListener = l }

    // ── 启动 / 停止 ──────────────────────────────────────
    @Synchronized
    fun start(localIp: String, localSipPort: Int, serverIp: String, serverPort: Int) {
        this.localIp = localIp
        this.localSipPort = localSipPort
        this.serverIp = serverIp
        this.serverPort = serverPort

        // 如果旧 socket 还在，先关闭
        val old = socket
        if (old != null) {
            Log.i(tag, "start(): closing old socket before restart")
            running.set(false)
            try { old.close() } catch (_: Exception) {}
            socket = null
            Thread.sleep(100) // 等旧 recv 线程退出
        }

        // 重置注册状态
        registerCallId = null
        registerCseq = 1
        registerFutures.clear()

        socket = DatagramSocket(localSipPort)
        running.set(true)
        Log.i(tag, "start(): socket bound on $localIp:$localSipPort, server=$serverIp:$serverPort")
        thread(name = "sip-recv", isDaemon = true) {
            val buf = ByteArray(64 * 1024)
            Log.i(tag, "recv thread started")
            while (running.get()) {
                try {
                    val pkt = DatagramPacket(buf, buf.size)
                    val s = socket ?: break
                    s.receive(pkt)
                    val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                    logRecv(msg)
                    handleIncoming(msg)
                } catch (e: Exception) {
                    if (running.get()) {
                        Log.w(tag, "recv loop error: ${e.javaClass.simpleName}: ${e.message}")
                    }
                }
            }
            Log.i(tag, "recv thread exited")
        }
    }

    fun stop() {
        running.set(false)
        keepAliveRunning.set(false)
        registered.set(false)
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        registerFutures.clear()
        callDialogs.clear()
    }

    // ── 注册 ─────────────────────────────────────────────
    fun register(username: String, password: String, expiresSeconds: Int = 120): CompletableFuture<Boolean> {
        this.username = username
        this.password = password
        this.desiredExpiresSeconds = expiresSeconds

        val future = CompletableFuture<Boolean>()
        registerFutures[username] = future

        val callId = registerCallId ?: UUID.randomUUID().toString().also { registerCallId = it }
        registerCseq = 1
        val req = buildRegisterRequest(expiresSeconds, callId, cseq = registerCseq, authHeader = null)

        // 首次发送
        Log.i(tag, "register(): sending REGISTER for '$username' to $serverIp:$serverPort")
        send(req)

        // 带重传的超时守护（UDP 不可靠，需要多次发送）
        thread(name = "sip-reg-timeout", isDaemon = true) {
            try {
                for (i in 1..4) {
                    Thread.sleep(2000)
                    if (future.isDone) return@thread
                    Log.w(tag, "register(): no response yet, retransmit #$i")
                    send(req)
                }
                // 最后再等 4 秒
                Thread.sleep(4000)
                if (!future.isDone) {
                    Log.e(tag, "register(): timeout after retransmissions")
                    registerFutures.remove(username)
                    listener.onRegisterFailed(username, "timeout")
                    future.complete(false)
                }
            } catch (_: Exception) {}
        }

        return future
    }

    // ── 收到消息的入口 ───────────────────────────────────
    private fun handleIncoming(raw: String) {
        val msg = parse(raw)
        if (msg == null) {
            Log.w(tag, "Failed to parse incoming SIP message")
            return
        }
        when (msg) {
            is SipMessage.Response -> {
                val cseq = msg.header("cseq")
                if (cseq == null) { Log.w(tag, "Response missing CSeq"); return }
                val parts = cseq.trim().split(Regex("\\s+"))
                if (parts.size < 2) { Log.w(tag, "CSeq malformed: $cseq"); return }
                val method = parts[1].uppercase()
                Log.i(tag, "Response ${msg.statusCode} for $method")
                when (method) {
                    "REGISTER" -> handleRegisterResponse(msg)
                    "INVITE" -> handleInviteResponse(msg)
                    "BYE" -> handleByeResponse(msg)
                    else -> Log.d(tag, "Ignoring response for $method")
                }
            }
            is SipMessage.Request -> {
                Log.i(tag, "Request: ${msg.method} ${msg.uri}")
                when (msg.method) {
                    "INVITE" -> handleInviteRequest(msg)
                    "ACK" -> handleAckRequest(msg)
                    "BYE" -> handleByeRequest(msg)
                    "CANCEL" -> handleCancelRequest(msg)
                    "OPTIONS" -> handleOptionsServerRequest(msg)
                    else -> Log.d(tag, "Ignoring request method: ${msg.method}")
                }
            }
        }
    }

    private fun handleRegisterResponse(resp: SipMessage.Response) {
        val user = username ?: return
        when (resp.statusCode) {
            200 -> {
                val future = registerFutures.remove(user)
                registered.set(true)
                startKeepAlive()
                listener.onRegistered(user, "sip:$user@$serverIp:$localSipPort")
                future?.complete(true)
            }
            401 -> {
                val www = resp.header("www-authenticate") ?: resp.header("proxy-authenticate")
                if (www.isNullOrBlank()) {
                    registerFutures.remove(user)?.complete(false)
                    listener.onRegisterFailed(user, "401 without WWW-Authenticate")
                    return
                }
                val auth = buildDigestAuth(www, "REGISTER", "sip:$serverIp", user, password ?: "")
                val callId = resp.header("call-id") ?: registerCallId ?: UUID.randomUUID().toString().also { registerCallId = it }
                val cseq = parseCSeqNumber(resp.header("cseq")) + 1
                registerCseq = cseq
                send(buildRegisterRequest(desiredExpiresSeconds, callId, cseq, auth))
            }
            else -> {
                val future = registerFutures.remove(user)
                listener.onRegisterFailed(user, "REGISTER failed: ${resp.statusCode}")
                future?.complete(false)
            }
        }
    }

    // ── KeepAlive（OPTIONS + 重注册）────────────────────
    private fun startKeepAlive() {
        if (!keepAliveRunning.compareAndSet(false, true)) return
        keepAliveThread = thread(name = "sip-keepalive", isDaemon = true) {
            var optionsCseq = 1
            var lastOptionsAt = 0L
            var lastRegisterAt = 0L
            while (running.get() && keepAliveRunning.get()) {
                try {
                    if (!registered.get()) { Thread.sleep(500); continue }
                    val now = System.currentTimeMillis()
                    val u = username
                    if (u != null && now - lastOptionsAt >= 20_000) {
                        send(buildOptionsRequest(u, optionsCseq++))
                        lastOptionsAt = now
                    }
                    if (now - lastRegisterAt >= 60_000) {
                        val callId = registerCallId ?: UUID.randomUUID().toString().also { registerCallId = it }
                        registerCseq += 1
                        send(buildRegisterRequest(desiredExpiresSeconds, callId, registerCseq, authHeader = null))
                        lastRegisterAt = now
                    }
                    Thread.sleep(500)
                } catch (_: Exception) {}
            }
        }
    }

    // ── 构造 SIP 消息 ────────────────────────────────────
    private fun buildRegisterRequest(expiresSeconds: Int, callId: String, cseq: Int, authHeader: String?): String {
        val user = username ?: error("username not set")
        val fromTag = UUID.randomUUID().toString().replace("-", "").take(10)
        val headers = LinkedHashMap<String, String>()
        headers["Via"] = "SIP/2.0/UDP $localIp:$localSipPort;branch=${branch()};rport"
        headers["Max-Forwards"] = "70"
        headers["From"] = "<sip:$user@$serverIp>;tag=$fromTag"
        headers["To"] = "<sip:$user@$serverIp>"
        headers["Call-ID"] = callId
        headers["CSeq"] = "$cseq REGISTER"
        headers["Contact"] = "<sip:$user@$localIp:$localSipPort;transport=udp>"
        headers["Expires"] = expiresSeconds.toString()
        headers["User-Agent"] = "sip4-android"
        if (!authHeader.isNullOrBlank()) {
            headers["Authorization"] = authHeader
        }
        return buildMessage("REGISTER sip:$serverIp SIP/2.0", headers, null, null)
    }

    private fun buildOptionsRequest(username: String, cseq: Int): String {
        val callId = UUID.randomUUID().toString()
        val fromTag = UUID.randomUUID().toString().replace("-", "").take(10)
        val headers = LinkedHashMap<String, String>()
        headers["Via"] = "SIP/2.0/UDP $localIp:$localSipPort;branch=${branch()};rport"
        headers["Max-Forwards"] = "70"
        headers["From"] = "<sip:$username@$serverIp>;tag=$fromTag"
        headers["To"] = "<sip:$serverIp>"
        headers["Call-ID"] = callId
        headers["CSeq"] = "$cseq OPTIONS"
        headers["Contact"] = "<sip:$username@$localIp:$localSipPort;transport=udp>"
        headers["User-Agent"] = "sip4-android"
        return buildMessage("OPTIONS sip:$serverIp:$serverPort SIP/2.0", headers, null, null)
    }

    // ── 网络发送 ─────────────────────────────────────────
    private fun send(msg: String) {
        try {
            logSend(msg)
            val data = msg.toByteArray(Charsets.UTF_8)
            val addr = InetAddress.getByName(serverIp)
            val s = socket
            if (s == null || s.isClosed) {
                Log.e(tag, "Cannot send: socket is null or closed")
                return
            }
            s.send(DatagramPacket(data, data.size, addr, serverPort))
            Log.d(tag, "Sent ${data.size} bytes to $serverIp:$serverPort")
        } catch (e: Exception) {
            Log.e(tag, "send failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    // ── 消息序列化 / 反序列化 ────────────────────────────
    private fun buildMessage(startLine: String, headers: LinkedHashMap<String, String>, contentType: String?, body: String?): String {
        val b = body ?: ""
        if (!contentType.isNullOrBlank()) {
            headers["Content-Type"] = contentType
        }
        headers["Content-Length"] = b.toByteArray(Charsets.UTF_8).size.toString()
        val sb = StringBuilder()
        sb.append(startLine).append("\r\n")
        for ((k, v) in headers) {
            sb.append(k).append(": ").append(v).append("\r\n")
        }
        sb.append("\r\n")
        if (b.isNotEmpty()) sb.append(b)
        return sb.toString()
    }

    private fun parse(raw: String): SipMessage? {
        // Handle both \r\n and \n line endings
        val normalized = raw.replace("\r\n", "\n")
        val parts = normalized.split("\n\n", limit = 2)
        val head = parts.getOrNull(0) ?: return null
        val body = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
        val lines = head.split("\n")
        if (lines.isEmpty()) return null
        val start = lines[0].trim()
        val headers = LinkedHashMap<String, MutableList<String>>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val k = line.substring(0, idx).trim().lowercase()
            val v = line.substring(idx + 1).trim()
            headers.getOrPut(k) { ArrayList(1) }.add(v)
        }
        val hdrs: Map<String, List<String>> = headers.mapValues { it.value.toList() }
        return if (start.startsWith("SIP/2.0")) {
            val sp = start.split(Regex("\\s+"), limit = 3)
            val code = sp.getOrNull(1)?.toIntOrNull() ?: return null
            SipMessage.Response(code, sp.getOrNull(2) ?: "", hdrs, body)
        } else {
            val sp = start.split(Regex("\\s+"), limit = 3)
            if (sp.size < 3) return null
            SipMessage.Request(sp[0].uppercase(), sp[1], hdrs, body)
        }
    }

    // ── 日志 ─────────────────────────────────────────────
    private fun logSend(msg: String) {
        try {
            Log.d(tag, "========== SEND ==========")
            for (line in msg.lines().take(20)) {
                Log.d(tag, ">> $line")
            }
        } catch (_: Exception) {}
    }

    private fun logRecv(msg: String) {
        try {
            Log.d(tag, "========== RECV ==========")
            for (line in msg.lines().take(20)) {
                Log.d(tag, "<< $line")
            }
        } catch (_: Exception) {}
    }

    // ── Digest 认证 ──────────────────────────────────────
    private fun parseCSeqNumber(cseq: String?): Int {
        if (cseq == null) return 0
        return cseq.trim().split(Regex("\\s+")).firstOrNull()?.toIntOrNull() ?: 0
    }

    private fun branch(): String = "z9hG4bK" + UUID.randomUUID().toString().replace("-", "")

    private fun buildDigestAuth(wwwAuthenticate: String, method: String, uri: String, username: String, password: String): String {
        val params = parseDigestParams(wwwAuthenticate)
        val realm = params["realm"] ?: ""
        val nonce = params["nonce"] ?: ""
        val qop = params["qop"]
        val nc = "00000001"
        val cnonce = UUID.randomUUID().toString().replace("-", "").take(16)

        val ha1 = md5("$username:$realm:$password")
        val ha2 = md5("$method:$uri")
        val response = if (!qop.isNullOrBlank() && qop.contains("auth")) {
            md5("$ha1:$nonce:$nc:$cnonce:auth:$ha2")
        } else {
            md5("$ha1:$nonce:$ha2")
        }

        val sb = StringBuilder()
        sb.append("Digest ")
        sb.append("username=\"").append(username).append("\", ")
        sb.append("realm=\"").append(realm).append("\", ")
        sb.append("nonce=\"").append(nonce).append("\", ")
        sb.append("uri=\"").append(uri).append("\", ")
        if (!qop.isNullOrBlank() && qop.contains("auth")) {
            sb.append("qop=auth, ")
            sb.append("nc=").append(nc).append(", ")
            sb.append("cnonce=\"").append(cnonce).append("\", ")
        }
        sb.append("response=\"").append(response).append("\", ")
        sb.append("algorithm=MD5")
        return sb.toString()
    }

    private fun parseDigestParams(header: String): Map<String, String> {
        val idx = header.indexOf("Digest", ignoreCase = true)
        val s = if (idx >= 0) header.substring(idx + 6) else header
        val out = LinkedHashMap<String, String>()
        for (p in s.split(',')) {
            val kv = p.trim()
            val eq = kv.indexOf('=')
            if (eq <= 0) continue
            val k = kv.substring(0, eq).trim().lowercase()
            val v = kv.substring(eq + 1).trim().trim('"')
            out[k] = v
        }
        return out
    }

    private fun md5(s: String): String {
        val md = MessageDigest.getInstance("MD5")
        val dig = md.digest(s.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(dig.size * 2)
        for (b in dig) sb.append(String.format("%02x", b))
        return sb.toString()
    }

    // ── 通话信令：发起/接听/挂断 ─────────────────────────

    fun invite(targetUser: String, localSdpBody: String): String {
        val callId = UUID.randomUUID().toString()
        val fromTag = UUID.randomUUID().toString().replace("-", "").take(10)
        val dialog = CallDialog(
            callId = callId, isOutgoing = true,
            localTag = fromTag, remoteUser = targetUser,
            localCseq = 1, localSdpBody = localSdpBody,
            state = CallDialog.DState.TRYING
        )
        callDialogs[callId] = dialog
        val req = buildInviteRequest(targetUser, callId, 1, fromTag, localSdpBody, null)
        Log.i(tag, "invite(): sending INVITE callId=$callId target=$targetUser")
        send(req)

        // UDP 下 INVITE 可能丢包；在未收到任何响应前做有限重传。
        thread(name = "sip-invite-retx-$callId", isDaemon = true) {
            try {
                for (i in 1..4) {
                    Thread.sleep(1200)
                    val d = callDialogs[callId] ?: return@thread
                    if (d.inviteResponseReceived || d.state == CallDialog.DState.TERMINATED || !d.isOutgoing) {
                        return@thread
                    }
                    Log.w(tag, "invite(): no response yet, retransmit #$i callId=$callId")
                    send(req)
                }
                Thread.sleep(3200)
                val d = callDialogs[callId]
                if (d != null && !d.inviteResponseReceived && d.state != CallDialog.DState.TERMINATED && d.isOutgoing) {
                    callDialogs.remove(callId)
                    Log.e(tag, "invite(): timeout without any response, callId=$callId")
                    callListener?.onCallFailed(callId, "INVITE 超时，对方未响应")
                }
            } catch (_: Exception) {}
        }
        return callId
    }

    fun answer(callId: String, localSdpBody: String) {
        val dialog = callDialogs[callId] ?: return
        dialog.state = CallDialog.DState.CONFIRMED
        dialog.ackReceived = false
        val resp = buildResponseForInvite(200, "OK", dialog, "application/sdp", localSdpBody)
        send(resp)

        // RFC 3261: UAS MUST retransmit 200 OK until ACK received
        thread(name = "sip-200ok-retx-$callId", isDaemon = true) {
            var interval = 500L
            val maxInterval = 4000L
            val deadline = System.currentTimeMillis() + 32_000L
            try {
                while (System.currentTimeMillis() < deadline) {
                    Thread.sleep(interval)
                    val d = callDialogs[callId]
                    if (d == null || d.ackReceived || d.state == CallDialog.DState.TERMINATED) {
                        Log.i(tag, "200 OK retransmission stopped for $callId (ack=${d?.ackReceived}, state=${d?.state})")
                        return@thread
                    }
                    Log.w(tag, "Retransmitting 200 OK for call $callId (interval=${interval}ms)")
                    send(resp)
                    interval = (interval * 2).coerceAtMost(maxInterval)
                }
                Log.e(tag, "200 OK retransmission timeout for $callId, no ACK received")
                // No ACK after 32s — terminate the call
                val d = callDialogs.remove(callId)
                if (d != null) {
                    d.state = CallDialog.DState.TERMINATED
                    callListener?.onCallEnded(callId, "ACK 超时")
                }
            } catch (_: Exception) {}
        }
    }

    fun hangup(callId: String) {
        val dialog = callDialogs[callId] ?: return
        if (dialog.state == CallDialog.DState.CONFIRMED) {
            dialog.localCseq++
            val bye = buildByeRequest(dialog)
            send(bye)
        } else if (dialog.isOutgoing && dialog.state != CallDialog.DState.TERMINATED) {
            val cancel = buildCancelRequest(dialog)
            send(cancel)
        } else if (!dialog.isOutgoing) {
            val resp = buildResponseForInvite(486, "Busy Here", dialog, null, null)
            send(resp)
        }
        dialog.state = CallDialog.DState.TERMINATED
        callDialogs.remove(callId)
        callListener?.onCallEnded(callId, "本地挂断")
    }

    fun reject(callId: String, statusCode: Int = 486) {
        val dialog = callDialogs[callId] ?: return
        val resp = buildResponseForInvite(statusCode, "Busy Here", dialog, null, null)
        send(resp)
        dialog.state = CallDialog.DState.TERMINATED
        callDialogs.remove(callId)
    }

    // ── 通话信令处理 ─────────────────────────────────────

    private fun handleInviteRequest(msg: SipMessage.Request) {
        val callId = msg.header("call-id") ?: return
        val fromHeader = msg.header("from") ?: return
        val toHeader = msg.header("to") ?: return
        val cseqHeader = msg.header("cseq") ?: return
        val vias = msg.headers["via"] ?: emptyList()
        val contact = msg.header("contact")

        // Clean up stale / terminated dialogs before checking busy state
        callDialogs.entries.removeIf { (_, d) ->
            d.state == CallDialog.DState.TERMINATED
        }

        // If already in an active call, reject with Busy Here
        val activeDialog = callDialogs.values.firstOrNull {
            it.state == CallDialog.DState.CONFIRMED || it.state == CallDialog.DState.RINGING
        }
        if (activeDialog != null) {
            Log.w(tag, "Rejecting INVITE: already in call ${activeDialog.callId} (state=${activeDialog.state})")
            val localTag = UUID.randomUUID().toString().replace("-", "").take(10)
            val tmpDialog = CallDialog(
                callId = callId, isOutgoing = false,
                localTag = localTag, remoteUser = extractUser(fromHeader),
                incomingVias = vias, incomingFrom = fromHeader,
                incomingTo = toHeader, incomingCseq = cseqHeader
            )
            val busy = buildResponseForInvite(486, "Busy Here", tmpDialog, null, null)
            send(busy)
            return
        }

        val localTag = UUID.randomUUID().toString().replace("-", "").take(10)
        val callerUri = extractUri(fromHeader)
        val callerDisplay = extractDisplayName(fromHeader)

        val dialog = CallDialog(
            callId = callId, isOutgoing = false,
            localTag = localTag,
            remoteTag = extractTag(fromHeader),
            remoteUser = extractUser(fromHeader),
            incomingVias = vias,
            incomingFrom = fromHeader,
            incomingTo = toHeader,
            incomingCseq = cseqHeader,
            remoteContact = contact,
            state = CallDialog.DState.RINGING
        )
        callDialogs[callId] = dialog

        // Send 100 Trying immediately, then 180 Ringing
        val trying = buildResponseForInvite(100, "Trying", dialog, null, null)
        send(trying)
        val ringing = buildResponseForInvite(180, "Ringing", dialog, null, null)
        send(ringing)

        val remoteSdp = msg.body?.let { SdpBuilder.parse(it) }
        callListener?.onIncomingCall(callId, callerUri, callerDisplay, remoteSdp)
    }

    private fun handleInviteResponse(resp: SipMessage.Response) {
        val callId = resp.header("call-id")
        if (callId == null) {
            Log.w(tag, "INVITE response missing Call-ID"); return
        }
        val dialog = callDialogs[callId]
        if (dialog == null) {
            Log.w(tag, "INVITE response ${resp.statusCode} for unknown callId: $callId, known ids: ${callDialogs.keys}"); return
        }
        if (!dialog.isOutgoing) {
            Log.w(tag, "INVITE response but dialog is not outgoing for callId: $callId"); return
        }
        dialog.inviteResponseReceived = true
        Log.i(tag, "handleInviteResponse: ${resp.statusCode} for callId=$callId, dialogState=${dialog.state}")

        when {
            resp.statusCode in 100..199 -> {
                dialog.remoteTag = extractTag(resp.header("to") ?: "")
                if (resp.statusCode == 180) {
                    dialog.state = CallDialog.DState.RINGING
                    callListener?.onCallRinging(callId)
                }
            }
            resp.statusCode in 200..299 -> {
                dialog.remoteTag = extractTag(resp.header("to") ?: "")
                dialog.remoteContact = resp.header("contact")
                dialog.state = CallDialog.DState.CONFIRMED
                val ack = buildAckRequest(dialog)
                send(ack)
                val remoteSdp = resp.body?.let { SdpBuilder.parse(it) }
                callListener?.onCallEstablished(callId, remoteSdp)
            }
            resp.statusCode == 401 || resp.statusCode == 407 -> {
                val www = resp.header("www-authenticate")
                    ?: resp.header("proxy-authenticate")
                if (www.isNullOrBlank()) {
                    callDialogs.remove(callId)
                    callListener?.onCallFailed(callId, "${resp.statusCode} without challenge")
                    return
                }
                dialog.remoteTag = extractTag(resp.header("to") ?: "")
                val user = username ?: return
                val pass = password ?: ""
                val auth = buildDigestAuth(
                    www, "INVITE",
                    "sip:${dialog.remoteUser}@$serverIp", user, pass
                )
                // ACK the challenge response
                val ackChallenge = buildAckRequest(dialog)
                send(ackChallenge)
                // Re-INVITE with auth
                dialog.localCseq++
                val req = buildInviteRequest(
                    dialog.remoteUser, callId, dialog.localCseq,
                    dialog.localTag, dialog.localSdpBody ?: "", auth
                )
                send(req)
            }
            else -> {
                dialog.remoteTag = extractTag(resp.header("to") ?: "")
                val ack = buildAckRequest(dialog)
                send(ack)
                callDialogs.remove(callId)
                callListener?.onCallFailed(callId, "INVITE failed: ${resp.statusCode} ${resp.reason}")
            }
        }
    }

    private fun handleAckRequest(msg: SipMessage.Request) {
        val callId = msg.header("call-id") ?: return
        val dialog = callDialogs[callId]
        if (dialog != null) {
            dialog.ackReceived = true
            Log.i(tag, "ACK received for call $callId — call fully established")
        } else {
            Log.w(tag, "ACK for unknown call $callId")
        }
    }

    private fun handleByeRequest(msg: SipMessage.Request) {
        val callId = msg.header("call-id") ?: return
        val vias = msg.headers["via"] ?: emptyList()
        val from = msg.header("from") ?: ""
        val to = msg.header("to") ?: ""
        val cseq = msg.header("cseq") ?: ""
        val ok = buildSimpleResponse(200, "OK", vias, from, to, callId, cseq)
        send(ok)
        callDialogs.remove(callId)
        callListener?.onCallEnded(callId, "对方挂断")
    }

    private fun handleByeResponse(resp: SipMessage.Response) {
        val callId = resp.header("call-id") ?: return
        if (resp.statusCode in 200..299) {
            callDialogs.remove(callId)
        }
    }

    private fun handleCancelRequest(msg: SipMessage.Request) {
        val callId = msg.header("call-id") ?: return
        val vias = msg.headers["via"] ?: emptyList()
        val from = msg.header("from") ?: ""
        val to = msg.header("to") ?: ""
        val cseq = msg.header("cseq") ?: ""
        val ok = buildSimpleResponse(200, "OK", vias, from, to, callId, cseq)
        send(ok)

        val dialog = callDialogs[callId]
        if (dialog != null && !dialog.isOutgoing) {
            if (dialog.state != CallDialog.DState.CONFIRMED) {
                // Not yet answered — send 487 Request Terminated
                val terminated = buildResponseForInvite(487, "Request Terminated", dialog, null, null)
                send(terminated)
            } else {
                Log.w(tag, "CANCEL received for CONFIRMED call $callId — treating as hangup")
            }
            dialog.state = CallDialog.DState.TERMINATED
            callDialogs.remove(callId)
            callListener?.onCallEnded(callId, "对方取消")
        }
    }

    private fun handleOptionsServerRequest(msg: SipMessage.Request) {
        val callId = msg.header("call-id") ?: return
        val vias = msg.headers["via"] ?: emptyList()
        val from = msg.header("from") ?: ""
        val to = msg.header("to") ?: ""
        val cseq = msg.header("cseq") ?: ""
        val ok = buildSimpleResponse(200, "OK", vias, from, to, callId, cseq)
        send(ok)
    }

    // ── 构造通话 SIP 消息 ────────────────────────────────

    private fun buildInviteRequest(
        targetUser: String, callId: String, cseq: Int,
        fromTag: String, sdpBody: String, authHeader: String?
    ): String {
        val user = username ?: error("not registered")
        val headers = LinkedHashMap<String, String>()
        headers["Via"] = "SIP/2.0/UDP $localIp:$localSipPort;branch=${branch()};rport"
        headers["Max-Forwards"] = "70"
        headers["From"] = "<sip:$user@$serverIp>;tag=$fromTag"
        headers["To"] = "<sip:$targetUser@$serverIp>"
        headers["Call-ID"] = callId
        headers["CSeq"] = "$cseq INVITE"
        headers["Contact"] = "<sip:$user@$localIp:$localSipPort;transport=udp>"
        headers["Allow"] = "INVITE, ACK, BYE, CANCEL, OPTIONS"
        headers["User-Agent"] = "sip4-android"
        if (!authHeader.isNullOrBlank()) {
            headers["Authorization"] = authHeader
        }
        return buildMessage("INVITE sip:$targetUser@$serverIp SIP/2.0", headers, "application/sdp", sdpBody)
    }

    private fun buildAckRequest(dialog: CallDialog): String {
        val user = username ?: error("not registered")
        val headers = LinkedHashMap<String, String>()
        headers["Via"] = "SIP/2.0/UDP $localIp:$localSipPort;branch=${branch()};rport"
        headers["Max-Forwards"] = "70"
        headers["From"] = "<sip:$user@$serverIp>;tag=${dialog.localTag}"
        val toTag = dialog.remoteTag?.let { ";tag=$it" } ?: ""
        headers["To"] = "<sip:${dialog.remoteUser}@$serverIp>$toTag"
        headers["Call-ID"] = dialog.callId
        headers["CSeq"] = "${dialog.localCseq} ACK"
        headers["User-Agent"] = "sip4-android"
        return buildMessage("ACK sip:${dialog.remoteUser}@$serverIp SIP/2.0", headers, null, null)
    }

    private fun buildByeRequest(dialog: CallDialog): String {
        val user = username ?: error("not registered")
        val headers = LinkedHashMap<String, String>()
        headers["Via"] = "SIP/2.0/UDP $localIp:$localSipPort;branch=${branch()};rport"
        headers["Max-Forwards"] = "70"
        headers["From"] = "<sip:$user@$serverIp>;tag=${dialog.localTag}"
        val toTag = dialog.remoteTag?.let { ";tag=$it" } ?: ""
        headers["To"] = "<sip:${dialog.remoteUser}@$serverIp>$toTag"
        headers["Call-ID"] = dialog.callId
        headers["CSeq"] = "${dialog.localCseq} BYE"
        headers["User-Agent"] = "sip4-android"
        return buildMessage("BYE sip:${dialog.remoteUser}@$serverIp SIP/2.0", headers, null, null)
    }

    private fun buildCancelRequest(dialog: CallDialog): String {
        val user = username ?: error("not registered")
        val headers = LinkedHashMap<String, String>()
        headers["Via"] = "SIP/2.0/UDP $localIp:$localSipPort;branch=${branch()};rport"
        headers["Max-Forwards"] = "70"
        headers["From"] = "<sip:$user@$serverIp>;tag=${dialog.localTag}"
        headers["To"] = "<sip:${dialog.remoteUser}@$serverIp>"
        headers["Call-ID"] = dialog.callId
        headers["CSeq"] = "1 CANCEL"
        headers["User-Agent"] = "sip4-android"
        return buildMessage("CANCEL sip:${dialog.remoteUser}@$serverIp SIP/2.0", headers, null, null)
    }

    private fun buildResponseForInvite(
        statusCode: Int, reason: String, dialog: CallDialog,
        contentType: String?, body: String?
    ): String {
        val sb = StringBuilder()
        sb.append("SIP/2.0 $statusCode $reason\r\n")
        for (via in dialog.incomingVias) {
            sb.append("Via: $via\r\n")
        }
        sb.append("From: ${dialog.incomingFrom}\r\n")
        val toBase = dialog.incomingTo ?: ""
        val toWithTag = if (toBase.contains("tag=")) toBase else "$toBase;tag=${dialog.localTag}"
        sb.append("To: $toWithTag\r\n")
        sb.append("Call-ID: ${dialog.callId}\r\n")
        sb.append("CSeq: ${dialog.incomingCseq}\r\n")
        val user = username ?: "unknown"
        sb.append("Contact: <sip:$user@$localIp:$localSipPort;transport=udp>\r\n")
        sb.append("User-Agent: sip4-android\r\n")
        val b = body ?: ""
        if (!contentType.isNullOrBlank()) {
            sb.append("Content-Type: $contentType\r\n")
        }
        sb.append("Content-Length: ${b.toByteArray(Charsets.UTF_8).size}\r\n")
        sb.append("\r\n")
        if (b.isNotEmpty()) sb.append(b)
        return sb.toString()
    }

    private fun buildSimpleResponse(
        statusCode: Int, reason: String, vias: List<String>,
        from: String, to: String, callId: String, cseq: String
    ): String {
        val sb = StringBuilder()
        sb.append("SIP/2.0 $statusCode $reason\r\n")
        for (via in vias) {
            sb.append("Via: $via\r\n")
        }
        sb.append("From: $from\r\n")
        sb.append("To: $to\r\n")
        sb.append("Call-ID: $callId\r\n")
        sb.append("CSeq: $cseq\r\n")
        sb.append("Content-Length: 0\r\n")
        sb.append("\r\n")
        return sb.toString()
    }

    // ── SIP 头解析辅助 ───────────────────────────────────

    private fun extractTag(header: String): String? {
        val idx = header.indexOf("tag=", ignoreCase = true)
        if (idx < 0) return null
        val start = idx + 4
        val rest = header.substring(start)
        val end = rest.indexOfFirst { it == ';' || it == '>' || it == ' ' || it == ',' }
        return if (end >= 0) rest.substring(0, end) else rest
    }

    private fun extractUri(header: String): String {
        val lt = header.indexOf('<')
        val gt = header.indexOf('>')
        return if (lt >= 0 && gt > lt) header.substring(lt + 1, gt) else header.trim()
    }

    private fun extractUser(header: String): String {
        val uri = extractUri(header)
        val userPart = uri.removePrefix("sip:").removePrefix("sips:")
        return userPart.substringBefore('@')
    }

    private fun extractDisplayName(header: String): String {
        val lt = header.indexOf('<')
        if (lt <= 0) return ""
        return header.substring(0, lt).trim().trim('"')
    }

    // ── 内部数据结构 ─────────────────────────────────────
    private sealed class SipMessage {
        abstract val headers: Map<String, List<String>>
        fun header(name: String): String? = headers[name.lowercase()]?.firstOrNull()

        data class Request(val method: String, val uri: String, override val headers: Map<String, List<String>>, val body: String?) : SipMessage()
        data class Response(val statusCode: Int, val reason: String, override val headers: Map<String, List<String>>, val body: String?) : SipMessage()
    }
}
