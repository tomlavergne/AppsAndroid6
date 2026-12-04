package fr.horloge.alarm

import android.content.Context
import fr.horloge.App

/** Commandes du minuteur, partagées par l'onglet Minuteur, la sonnerie (+1 min) et les autres apps (SET_TIMER). */
object Timer {
    private val store get() = App.instance.store

    enum class State { IDLE, RUNNING, PAUSED }

    fun state() = when {
        store.timerEnd > 0 -> State.RUNNING
        store.timerLeft > 0 -> State.PAUSED
        else -> State.IDLE
    }

    /** Temps restant (ms). */
    fun left(now: Long = System.currentTimeMillis()) = when (state()) {
        State.RUNNING -> (store.timerEnd - now).coerceAtLeast(0)
        State.PAUSED -> store.timerLeft
        State.IDLE -> 0
    }

    fun start(ctx: Context, duration: Long) {
        if (duration <= 0) return
        store.timerTotal = duration
        run(ctx, System.currentTimeMillis() + duration)
    }

    private fun run(ctx: Context, end: Long) {
        store.timerEnd = end
        store.timerLeft = 0
        Scheduler.scheduleTimer(ctx, end)
        Notifs.timerRunning(ctx, end)
    }

    fun pause(ctx: Context) {
        if (state() != State.RUNNING) return
        val left = left().coerceAtLeast(1)
        store.timerEnd = 0
        store.timerLeft = left
        Scheduler.cancelTimer(ctx)
        Notifs.cancelTimer(ctx)
    }

    fun resume(ctx: Context) {
        if (state() == State.PAUSED) run(ctx, System.currentTimeMillis() + store.timerLeft)
    }

    fun reset(ctx: Context) {
        store.timerEnd = 0
        store.timerLeft = 0
        Scheduler.cancelTimer(ctx)
        Notifs.cancelTimer(ctx)
    }

    fun addMinute(ctx: Context) {
        when (state()) {
            State.RUNNING -> { store.timerTotal += 60_000L; run(ctx, store.timerEnd + 60_000L) }
            State.PAUSED -> { store.timerTotal += 60_000L; store.timerLeft += 60_000L }
            State.IDLE -> start(ctx, 60_000L)
        }
    }
}
