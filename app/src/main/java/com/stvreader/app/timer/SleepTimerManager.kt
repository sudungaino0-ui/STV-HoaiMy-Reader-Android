package com.stvreader.app.timer

import android.os.CountDownTimer

class SleepTimerManager(
    private val onTickFormatted: (formatted: String) -> Unit,
    private val onExpired: () -> Unit
) {
    private var timer: CountDownTimer? = null

    val isActive: Boolean
        get() = timer != null

    fun startMinutes(minutes: Int) {
        cancel()
        if (minutes <= 0) return
        val totalMillis = minutes * 60_000L
        timer = object : CountDownTimer(totalMillis, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                val sec = (millisUntilFinished / 1000L).toInt()
                val m = sec / 60
                val s = sec % 60
                onTickFormatted(String.format("%02d:%02d", m, s))
            }

            override fun onFinish() {
                timer = null
                onExpired()
            }
        }.start()
    }

    fun cancel() {
        timer?.cancel()
        timer = null
    }
}
