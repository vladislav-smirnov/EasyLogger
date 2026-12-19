package fixture

@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS)
annotation class Log

class Counter {
    var calls = 0
    private fun next(): Int = ++calls
    @Log fun counted(): Int = next()
}

@Log fun branch(n: Int): Long {
    if (n < 0) return -1L
    when (n) {
        0 -> return 0L
        1 -> return 10L
    }
    for (i in 2..3) {
        println("visit=$i")
        if (i == n) return i * 10L
    }
    return 40L
}

@Log fun maybe(text: String?): String? = text?.uppercase()
@Log fun empty() {}
@Log fun explicit(): Unit {
    println("explicit")
    return Unit
}
@Log fun finish(early: Boolean) {
    println("before")
    if (early) return
    println("after")
}

class Host {
    context(prefix: String)
    @Log fun String.nested(suffix: String): String {
        @Log fun local(n: Int): Int {
            if (n < 0) return -n
            return n
        }
        val increment: (Int) -> Int = step@{ n ->
            if (n == 2) return@step 3
            0
        }
        return prefix + this + increment(local(-2)) + suffix
    }
}

private val failure = IllegalStateException("original")
private val replacement = IllegalArgumentException("replacement")

private fun effect(value: Int): Int {
    println("effect=$value")
    return value
}

@Log fun guarded(mode: Int): Int {
    try {
        if (mode >= 3) throw failure
        return effect(1)
    } finally {
        println("finally")
        if (mode == 1 || mode == 4) return effect(2)
        if (mode == 2 || mode == 5) throw replacement
    }
}

@Log fun fail(): Nothing = throw failure

data class State(var count: Int?)

@Log fun update(state: State): State {
    try {
        return state
    } finally {
        state.count = (state.count ?: 0) + 1
    }
}

interface Contract {
    @Log fun plain(value: Int): Int
}

@Log class Implementation : Contract {
    override fun plain(value: Int): Int = value + 1
}

class Delegate(target: Contract) : Contract by target

private var formats = 0

class Dangerous(private val recurse: Boolean) {
    override fun toString(): String {
        formats++
        check(formats < 5) { "recursive formatting" }
        if (recurse) return if (echo(this) === this) "same" else "different"
        error("formatting failed")
    }
}

data class Wrapper(val value: Dangerous)
data class Custom(val value: String) {
    override fun toString(): String {
        formats++
        return "unexpected"
    }
}

@Log fun echo(value: Dangerous): Dangerous = value
@Log fun wrapped(value: Wrapper): Wrapper = value
@Log fun custom(value: Custom): Custom = value
@Log fun <T> identity(value: T): T = value

fun main(args: Array<String>) {
    when (args.single()) {
        "counter" -> {
            val counter = Counter()
            println("value=${counter.counted()}, calls=${counter.calls}")
        }
        "paths" -> for (n in -1..4) println("value=${branch(n)}")
        "types" -> {
            println("value=${maybe(null)}")
            println("value=${maybe("ok")}")
            val units = listOf(empty(), explicit(), finish(true), finish(false))
            println("units=${units.count { it === Unit }}")
        }
        "nested" -> with(Host()) {
            with("pre") { println("value=${"fix".nested("!")}") }
        }
        "finally" -> {
            for (mode in 0..5) {
                try {
                    println("value=${guarded(mode)}")
                } catch (e: Exception) {
                    check(e === if (mode == 3) failure else replacement)
                    println("caught=${e.javaClass.simpleName}:${e.message}")
                }
            }
            try {
                fail()
            } catch (e: IllegalStateException) {
                check(e === failure)
                println("caught=${e.message}")
            }
        }
        "mutation" -> {
            val state = State(null)
            check(update(state) === state)
            println("count=${state.count}")
        }
        "controls" -> println("value=${Delegate(Implementation()).plain(4)}")
        "throwing", "recursive" -> {
            val item = Dangerous(args.single() == "recursive")
            check(echo(item) === item)
            val wrapper = Wrapper(item)
            check(wrapped(wrapper) === wrapper)
            val instance = Custom("safe")
            check(custom(instance) === instance)
            check(identity<Any?>(item) === item)
            println("formats=$formats")
        }
        "generic" -> for (value in listOf(null, "ok", 4, true)) {
            println("value=${identity<Any?>(value)}")
        }
        else -> error("Unknown scenario")
    }
}
