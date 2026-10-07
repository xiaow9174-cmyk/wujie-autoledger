package com.autoledger.util

import java.security.MessageDigest

/**
 * 通知指纹，用于判断两条通知是不是同一件事被重复投递。
 *
 * **改这个函数时注意分隔符不要引入不可打印字符。** 它在本项目的历史版本里曾经混进过一个不可见
 * 的控制字符（U+0001），肉眼完全看不出来，最后靠逐字符 dump 才定位到。
 */
object Fingerprint {

    fun of(vararg parts: String?): String {
        val raw = parts.joinToString(SEPARATOR) { it.orEmpty() }
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    private const val SEPARATOR = "|"
}
