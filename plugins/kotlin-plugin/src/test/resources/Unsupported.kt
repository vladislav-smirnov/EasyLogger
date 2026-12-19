package fixture

annotation class Log

@Log suspend fun suspended() = 1
@Log inline fun inlined(block: () -> Int) = block()
@Log tailrec fun countdown(n: Int): Int = if (n == 0) 3 else countdown(n - 1)

@Log fun nonLocal(early: Boolean): Int {
    println("start")
    run { if (early) return 4 }
    return 5
}

suspend fun main() {
    println(suspended())
    println(inlined { 2 })
    println(countdown(100_000))
    println(nonLocal(true))
    println(nonLocal(false))
}
