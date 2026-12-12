package com.muschimeister.gym

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SetEntry(val time: Long, val exercise: Exercise, val reps: Int)

object WorkoutLog {
    private const val KEY = "sets"

    private fun prefs(context: Context) =
        context.getSharedPreferences("workout", Context.MODE_PRIVATE)

    // Newest first, one "time|EXERCISE|reps" line per set.
    fun load(context: Context): List<SetEntry> =
        prefs(context).getString(KEY, "").orEmpty().lines().mapNotNull { line ->
            runCatching {
                val (time, name, reps) = line.split("|")
                SetEntry(time.toLong(), Exercise.valueOf(name), reps.toInt())
            }.getOrNull()
        }

    fun add(context: Context, exercise: Exercise, reps: Int): List<SetEntry> {
        val all = (listOf(SetEntry(System.currentTimeMillis(), exercise, reps)) + load(context))
            .take(500)
        prefs(context).edit()
            .putString(KEY, all.joinToString("\n") { "${it.time}|${it.exercise.name}|${it.reps}" })
            .apply()
        return all
    }

    fun todayCount(entries: List<SetEntry>) = entries.count { DateUtils.isToday(it.time) }
}

@Composable
fun HistoryPanel(entries: List<SetEntry>) {
    val format = SimpleDateFormat("dd MMM  HH:mm", Locale.US)
    LazyColumn(
        Modifier.fillMaxSize().background(Panel).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Label("HISTORY", 20, Amber) }
        if (entries.isEmpty()) item { Label("NO SETS YET", 14, Cream) }
        items(entries) {
            Label("${format.format(Date(it.time))}  ${it.exercise.label}  x${it.reps}", 13, Cream)
        }
    }
}

@Composable
fun RestPanel(seconds: Int, onSkip: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Panel),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Label("REST", 24, Amber)
        Label(seconds.toString(), 96, Cream)
        FlatButton("SKIP REST", false, onClick = onSkip)
    }
}
