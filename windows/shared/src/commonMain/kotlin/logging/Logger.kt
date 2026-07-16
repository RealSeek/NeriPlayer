package logging

/**
 * 跨平台日志接口
 * 提供统一的日志记录功能，避免依赖 Android 特定的 Log 类
 */
interface Logger {
    fun d(tag: String, message: String)
    fun w(tag: String, message: String, throwable: Throwable? = null)
    fun e(tag: String, message: String, throwable: Throwable? = null)
    fun i(tag: String, message: String)
}

/**
 * 默认控制台日志实现
 */
object ConsoleLogger : Logger {
    override fun d(tag: String, message: String) {
        println("DEBUG [$tag] $message")
    }

    override fun w(tag: String, message: String, throwable: Throwable?) {
        println("WARN [$tag] $message")
        throwable?.printStackTrace()
    }

    override fun e(tag: String, message: String, throwable: Throwable?) {
        println("ERROR [$tag] $message")
        throwable?.printStackTrace()
    }

    override fun i(tag: String, message: String) {
        println("INFO [$tag] $message")
    }
}

/**
 * 全局日志实例
 */
object NPLogger {
    private var logger: Logger = ConsoleLogger

    fun setLogger(customLogger: Logger) {
        logger = customLogger
    }

    fun d(tag: String, message: String) = logger.d(tag, message)
    fun w(tag: String, message: String, throwable: Throwable? = null) = logger.w(tag, message, throwable)
    fun e(tag: String, message: String, throwable: Throwable? = null) = logger.e(tag, message, throwable)
    fun i(tag: String, message: String) = logger.i(tag, message)
}
