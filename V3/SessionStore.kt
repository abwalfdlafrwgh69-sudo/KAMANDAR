package com.kamandar.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.Locale

data class MetricSample(
    val capturedAt: Long,
    val cpuPercent: Double?,
    val ramAvailableMb: Double?,
    val batteryTempC: Double?,
    val thermalStatus: String,
    val thermalHeadroom: Double?,
    val displayRefreshHz: Double?,
    val networkType: String
)

data class SessionSummary(
    val id: Long,
    val startedAt: Long,
    val endedAt: Long?,
    val gameName: String,
    val mode: String,
    val profile: String,
    val status: String,
    val sampleCount: Int,
    val averageCpu: Double?,
    val peakBatteryTemp: Double?,
    val averageThermalHeadroom: Double?
)

data class ChartSample(
    val capturedAt: Long,
    val cpuPercent: Double?,
    val batteryTempC: Double?,
    val thermalHeadroom: Double?
)

data class SessionComparison(
    val older: SessionSummary,
    val newer: SessionSummary
)

class SessionStore(context: Context) : SQLiteOpenHelper(
    context.applicationContext, "kamandar_v3_sessions.db", null, 1
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE sessions(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                started_at INTEGER NOT NULL,
                ended_at INTEGER,
                game_name TEXT NOT NULL,
                mode TEXT NOT NULL,
                profile TEXT NOT NULL,
                status TEXT NOT NULL
            )""".trimIndent()
        )
        db.execSQL(
            """CREATE TABLE samples(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                session_id INTEGER NOT NULL,
                captured_at INTEGER NOT NULL,
                cpu_pct REAL,
                ram_available_mb REAL,
                battery_temp_c REAL,
                thermal_status TEXT NOT NULL,
                thermal_headroom REAL,
                display_refresh_hz REAL,
                network_type TEXT NOT NULL,
                FOREIGN KEY(session_id) REFERENCES sessions(id) ON DELETE CASCADE
            )""".trimIndent()
        )
        db.execSQL("CREATE INDEX idx_samples_session_time ON samples(session_id, captured_at)")
        db.execSQL(
            """CREATE TABLE events(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                session_id INTEGER NOT NULL,
                event_at INTEGER NOT NULL,
                event_type TEXT NOT NULL,
                detail TEXT NOT NULL,
                FOREIGN KEY(session_id) REFERENCES sessions(id) ON DELETE CASCADE
            )""".trimIndent()
        )
        db.execSQL("CREATE INDEX idx_events_session_time ON events(session_id, event_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Versioned migrations will be added here; never delete existing user sessions.
    }

    fun createSession(gameName: String, mode: String, profile: String): Long {
        val values = ContentValues().apply {
            put("started_at", System.currentTimeMillis())
            putNull("ended_at")
            put("game_name", gameName)
            put("mode", mode)
            put("profile", profile)
            put("status", "ACTIVE")
        }
        return writableDatabase.insertOrThrow("sessions", null, values)
    }

    fun recordSample(sessionId: Long, sample: MetricSample) {
        val values = ContentValues().apply {
            put("session_id", sessionId)
            put("captured_at", sample.capturedAt)
            putNullable("cpu_pct", sample.cpuPercent)
            putNullable("ram_available_mb", sample.ramAvailableMb)
            putNullable("battery_temp_c", sample.batteryTempC)
            put("thermal_status", sample.thermalStatus)
            putNullable("thermal_headroom", sample.thermalHeadroom)
            putNullable("display_refresh_hz", sample.displayRefreshHz)
            put("network_type", sample.networkType)
        }
        writableDatabase.insert("samples", null, values)
    }

    private fun ContentValues.putNullable(key: String, value: Double?) {
        if (value == null || !value.isFinite()) putNull(key) else put(key, value)
    }

    fun finishSession(sessionId: Long, status: String = "COMPLETED") {
        val values = ContentValues().apply {
            put("ended_at", System.currentTimeMillis())
            put("status", status)
        }
        writableDatabase.update("sessions", values, "id=?", arrayOf(sessionId.toString()))
    }

    fun getSessionStatus(sessionId: Long): String? {
        readableDatabase.rawQuery(
            "SELECT status FROM sessions WHERE id=? LIMIT 1",
            arrayOf(sessionId.toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }

    fun addEvent(sessionId: Long, type: String, detail: String) {
        val values = ContentValues().apply {
            put("session_id", sessionId)
            put("event_at", System.currentTimeMillis())
            put("event_type", type)
            put("detail", detail)
        }
        writableDatabase.insert("events", null, values)
    }

    fun recoverInterruptedSessions(exceptSessionId: Long? = null) {
        val db = writableDatabase
        if (exceptSessionId == null) {
            db.execSQL(
                "UPDATE sessions SET status='INTERRUPTED', ended_at=? WHERE status='ACTIVE'",
                arrayOf(System.currentTimeMillis())
            )
        } else {
            db.execSQL(
                "UPDATE sessions SET status='INTERRUPTED', ended_at=? WHERE status='ACTIVE' AND id<>?",
                arrayOf(System.currentTimeMillis(), exceptSessionId)
            )
        }
    }

    fun getRecentSessions(limit: Int = 20): List<SessionSummary> {
        val result = mutableListOf<SessionSummary>()
        val sql = """
            SELECT s.id, s.started_at, s.ended_at, s.game_name, s.mode, s.profile, s.status,
                   COUNT(m.id) AS sample_count,
                   AVG(m.cpu_pct) AS average_cpu,
                   MAX(m.battery_temp_c) AS peak_battery_temp,
                   AVG(m.thermal_headroom) AS average_headroom
            FROM sessions s
            LEFT JOIN samples m ON m.session_id=s.id
            GROUP BY s.id
            ORDER BY s.started_at DESC
            LIMIT ?
        """.trimIndent()
        readableDatabase.rawQuery(sql, arrayOf(limit.coerceIn(1, 100).toString())).use { c ->
            while (c.moveToNext()) {
                result.add(
                    SessionSummary(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        startedAt = c.getLong(c.getColumnIndexOrThrow("started_at")),
                        endedAt = c.nullableLong("ended_at"),
                        gameName = c.getString(c.getColumnIndexOrThrow("game_name")) ?: "Unknown",
                        mode = c.getString(c.getColumnIndexOrThrow("mode")) ?: "APP",
                        profile = c.getString(c.getColumnIndexOrThrow("profile")) ?: "BALANCED",
                        status = c.getString(c.getColumnIndexOrThrow("status")) ?: "UNKNOWN",
                        sampleCount = c.getInt(c.getColumnIndexOrThrow("sample_count")),
                        averageCpu = c.nullableDouble("average_cpu"),
                        peakBatteryTemp = c.nullableDouble("peak_battery_temp"),
                        averageThermalHeadroom = c.nullableDouble("average_headroom")
                    )
                )
            }
        }
        return result
    }

    fun getSamples(sessionId: Long, limit: Int = 1200): List<ChartSample> {
        val result = mutableListOf<ChartSample>()
        readableDatabase.rawQuery(
            """SELECT captured_at, cpu_pct, battery_temp_c, thermal_headroom
               FROM samples WHERE session_id=? ORDER BY captured_at ASC LIMIT ?""".trimIndent(),
            arrayOf(sessionId.toString(), limit.coerceIn(1, 5000).toString())
        ).use { c ->
            while (c.moveToNext()) {
                result.add(
                    ChartSample(
                        capturedAt = c.getLong(c.getColumnIndexOrThrow("captured_at")),
                        cpuPercent = c.nullableDouble("cpu_pct"),
                        batteryTempC = c.nullableDouble("battery_temp_c"),
                        thermalHeadroom = c.nullableDouble("thermal_headroom")
                    )
                )
            }
        }
        return result
    }

    fun latestComparison(): SessionComparison? {
        val latest = getRecentSessions(2)
        return if (latest.size >= 2) SessionComparison(latest[1], latest[0]) else null
    }

    fun exportCsv(sessionId: Long): String {
        val summary = getRecentSessions(100).firstOrNull { it.id == sessionId } ?: return ""
        val out = StringBuilder()
        out.append("session_id,started_at,ended_at,game,mode,profile,status\n")
        out.append(
            listOf(
                summary.id.toString(), summary.startedAt.toString(),
                summary.endedAt?.toString() ?: "", csv(summary.gameName),
                summary.mode, summary.profile, summary.status
            ).joinToString(",")
        ).append("\n\n")
        out.append("captured_at,cpu_pct,ram_available_mb,battery_temp_c,thermal_status,thermal_headroom,display_refresh_hz,network_type\n")
        readableDatabase.rawQuery(
            """SELECT captured_at,cpu_pct,ram_available_mb,battery_temp_c,thermal_status,
                      thermal_headroom,display_refresh_hz,network_type
               FROM samples WHERE session_id=? ORDER BY captured_at ASC""".trimIndent(),
            arrayOf(sessionId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.append(c.getLong(0)).append(',')
                out.append(c.getNullableString(1)).append(',')
                out.append(c.getNullableString(2)).append(',')
                out.append(c.getNullableString(3)).append(',')
                out.append(csv(c.getString(4) ?: "")).append(',')
                out.append(c.getNullableString(5)).append(',')
                out.append(c.getNullableString(6)).append(',')
                out.append(csv(c.getString(7) ?: "")).append("\n")
            }
        }
        return out.toString()
    }

    fun clearAllSessions() {
        writableDatabase.beginTransaction()
        try {
            writableDatabase.delete("events", null, null)
            writableDatabase.delete("samples", null, null)
            writableDatabase.delete("sessions", null, null)
            writableDatabase.setTransactionSuccessful()
        } finally {
            writableDatabase.endTransaction()
        }
    }

    private fun csv(value: String): String = "\"" + value.replace("\"", "\"\"") + "\""

    private fun android.database.Cursor.nullableLong(name: String): Long? {
        val index = getColumnIndexOrThrow(name)
        return if (isNull(index)) null else getLong(index)
    }

    private fun android.database.Cursor.nullableDouble(name: String): Double? {
        val index = getColumnIndexOrThrow(name)
        return if (isNull(index)) null else getDouble(index)
    }

    private fun android.database.Cursor.getNullableString(index: Int): String =
        if (isNull(index)) "" else getString(index) ?: ""

    fun getSessionEvents(sessionId: Long): List<Pair<Long, String>> {
        val result = mutableListOf<Pair<Long, String>>()
        readableDatabase.rawQuery(
            "SELECT event_at, event_type || ': ' || detail FROM events WHERE session_id=? ORDER BY event_at ASC",
            arrayOf(sessionId.toString())
        ).use { c ->
            while (c.moveToNext()) result.add(c.getLong(0) to (c.getString(1) ?: ""))
        }
        return result
    }
}
