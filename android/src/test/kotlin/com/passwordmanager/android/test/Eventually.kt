package com.passwordmanager.android.test

/** Attend une condition réalisée par un autre thread, sans durée fixe. */
fun eventually(timeoutMillis: Long = 10_000, condition: () -> Boolean) {
    val deadline = System.nanoTime() + timeoutMillis * 1_000_000
    while (!condition()) {
        check(System.nanoTime() < deadline) { "Condition not met after $timeoutMillis ms" }
        Thread.sleep(5)
    }
}
