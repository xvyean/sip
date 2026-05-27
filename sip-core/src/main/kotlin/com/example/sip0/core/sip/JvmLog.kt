package com.example.sip0.core.sip

import java.util.logging.Level
import java.util.logging.Logger

internal object Log {
    fun d(tag: String, message: String): Int {
        Logger.getLogger(tag).fine(message)
        return 0
    }

    fun i(tag: String, message: String): Int {
        Logger.getLogger(tag).info(message)
        return 0
    }

    fun w(tag: String, message: String): Int {
        Logger.getLogger(tag).warning(message)
        return 0
    }

    fun e(tag: String, message: String): Int {
        Logger.getLogger(tag).severe(message)
        return 0
    }

    fun e(tag: String, message: String, throwable: Throwable): Int {
        Logger.getLogger(tag).log(Level.SEVERE, message, throwable)
        return 0
    }
}
