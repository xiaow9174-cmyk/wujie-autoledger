package com.autoledger.diagnostics

import android.util.Log
import com.autoledger.BuildConfig

/**
 * logcat 输出策略。
 *
 * ## 现状先行：当前 logcat 里没有隐私信息
 *
 * 写这个类之前先做了一次审计：全项目只有 6 处 `Log.*` 调用，全部是服务连接/断开与失败提示，
 * **没有任何一处打印通知正文、金额、商户或 extras**。通知内容的落点是有意设计的——
 * 只进本机数据库（`debug_notification`），且要用户开着调试模式才写。
 *
 * 所以这里做的不是「修泄漏」，而是**把这条性质固化成代码约束**，让它不会被后来的改动人无意破坏。
 *
 * ## 唯一残留的风险：异常堆栈可能携带值
 *
 * `Log.w(TAG, "...", e)` 在 release 里会打印完整堆栈。Room / SQLite 的异常消息里可能带上
 * 绑定参数，而绑定参数可能是金额。所以 [failure] 在 release 只打**异常类名**，
 * 完整堆栈留给 debug 构建。
 *
 * ## 分级规则
 *
 * | 内容 | Debug | Release |
 * |---|---|---|
 * | 事件名 / 解析器名 / 成功失败 / 错误码 | ✅ | ✅ |
 * | 异常类名 | ✅ | ✅ |
 * | 异常堆栈 | ✅ | ❌ |
 * | 通知正文 / 金额 / 商户 / extras | ❌（这些进本机数据库，不进 logcat） | ❌ |
 */
object LogPolicy {

    /**
     * 结构性事件。可以进 release——它只说明「发生了什么」，不说明「内容是什么」。
     */
    fun event(tag: String, message: String) {
        Log.i(tag, message)
    }

    /**
     * 失败。**release 只打异常类名，不打堆栈**。
     *
     * @param what 发生了什么，不能包含通知内容或金额
     */
    fun failure(tag: String, what: String, error: Throwable) {
        if (BuildConfig.DEBUG) {
            Log.w(tag, what, error)
        } else {
            // 只留类名：够定位是哪一类问题，又不会把可能的绑定参数带进系统日志。
            Log.w(tag, "$what（${error.javaClass.simpleName}）")
        }
    }

    /**
     * 纯调试信息。**release 不输出**。
     *
     * 用 lambda 而不是字符串：release 下连字符串拼接都省掉。
     * 传进来的内容**仍然不允许**是通知正文或金额——要留证据请写 `debug_notification` 表。
     */
    fun debug(tag: String, message: () -> String) {
        if (BuildConfig.DEBUG) Log.d(tag, message())
    }
}
