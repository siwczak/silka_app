package pl.strengthtracker

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

internal data class Exercise(val id: Int, val name: String, val category: String)
internal data class DraftSet(val exerciseId: Int, val reps: Int, val weight: Double)
internal data class WorkoutSet(val exerciseId: Int, val exerciseName: String, val reps: Int, val weight: Double)
internal data class Workout(val id: Int, val date: String, val notes: String, val sets: List<WorkoutSet>)
internal data class WorkoutDraft(val date: String, val notes: String, val sets: List<DraftSet>)
internal data class WorkoutTemplate(val id: Int, val name: String, val sets: List<DraftSet>)
internal data class WeightEntry(val id: Int, val date: String, val weight: Double, val bodyFatPercentage: Double?, val muscleMassKg: Double?)
internal data class ProgressPoint(val date: String, val value: Double)
internal data class PersonalRecord(val exerciseName: String, val weight: Double, val reps: Int, val date: String, val estimatedOneRepMax: Double)

internal class LocalDatabase(context: Context) : SQLiteOpenHelper(context, "strength_tracker.db", null, 4) {
    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE exercises (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE, category TEXT NOT NULL DEFAULT 'inne')")
        db.execSQL("CREATE TABLE workouts (id INTEGER PRIMARY KEY AUTOINCREMENT, date TEXT NOT NULL, notes TEXT NOT NULL DEFAULT '')")
        db.execSQL("CREATE TABLE sets (id INTEGER PRIMARY KEY AUTOINCREMENT, workout_id INTEGER NOT NULL REFERENCES workouts(id) ON DELETE CASCADE, exercise_id INTEGER NOT NULL REFERENCES exercises(id), set_number INTEGER NOT NULL, reps INTEGER NOT NULL, weight REAL NOT NULL)")
        db.execSQL("CREATE TABLE bodyweight (id INTEGER PRIMARY KEY AUTOINCREMENT, date TEXT NOT NULL UNIQUE, weight REAL NOT NULL, body_fat_percentage REAL, muscle_mass_kg REAL)")
        db.execSQL("CREATE TABLE workout_draft (id INTEGER PRIMARY KEY CHECK (id = 1), date TEXT NOT NULL, notes TEXT NOT NULL DEFAULT '')")
        db.execSQL("CREATE TABLE workout_draft_sets (id INTEGER PRIMARY KEY AUTOINCREMENT, exercise_id INTEGER NOT NULL REFERENCES exercises(id), set_number INTEGER NOT NULL, reps INTEGER NOT NULL, weight REAL NOT NULL)")
        db.execSQL("CREATE TABLE workout_templates (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE)")
        db.execSQL("CREATE TABLE workout_template_sets (id INTEGER PRIMARY KEY AUTOINCREMENT, template_id INTEGER NOT NULL REFERENCES workout_templates(id) ON DELETE CASCADE, exercise_id INTEGER NOT NULL REFERENCES exercises(id), set_number INTEGER NOT NULL, reps INTEGER NOT NULL, weight REAL NOT NULL)")

        val defaults = listOf(
            "Przysiad ze sztangą" to "nogi",
            "Martwy ciąg" to "plecy",
            "Wyciskanie sztangi leżąc" to "klatka",
            "Wyciskanie żołnierskie (OHP)" to "barki",
            "Podciąganie" to "plecy",
            "Wiosłowanie sztangą" to "plecy",
        )
        defaults.forEach { (name, category) ->
            db.insertOrThrow("exercises", null, ContentValues().apply {
                put("name", name)
                put("category", category)
            })
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE bodyweight ADD COLUMN body_fat_percentage REAL")
            db.execSQL("ALTER TABLE bodyweight ADD COLUMN muscle_mass_kg REAL")
        }
        if (oldVersion < 3) {
            db.execSQL("CREATE TABLE workout_draft (id INTEGER PRIMARY KEY CHECK (id = 1), date TEXT NOT NULL, notes TEXT NOT NULL DEFAULT '')")
            db.execSQL("CREATE TABLE workout_draft_sets (id INTEGER PRIMARY KEY AUTOINCREMENT, exercise_id INTEGER NOT NULL REFERENCES exercises(id), set_number INTEGER NOT NULL, reps INTEGER NOT NULL, weight REAL NOT NULL)")
        }
        if (oldVersion < 4) {
            db.execSQL("CREATE TABLE workout_templates (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE)")
            db.execSQL("CREATE TABLE workout_template_sets (id INTEGER PRIMARY KEY AUTOINCREMENT, template_id INTEGER NOT NULL REFERENCES workout_templates(id) ON DELETE CASCADE, exercise_id INTEGER NOT NULL REFERENCES exercises(id), set_number INTEGER NOT NULL, reps INTEGER NOT NULL, weight REAL NOT NULL)")
        }
    }

    fun exercises(): List<Exercise> = readableDatabase.rawQuery(
        "SELECT id, name, category FROM exercises ORDER BY name", null,
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(Exercise(cursor.getInt(0), cursor.getString(1), cursor.getString(2)))
            }
        }
    }

    fun addExercise(name: String, category: String): Boolean {
        val values = ContentValues().apply {
            put("name", name.trim())
            put("category", category.trim().ifBlank { "inne" })
        }
        return writableDatabase.insertWithOnConflict(
            "exercises", null, values, SQLiteDatabase.CONFLICT_IGNORE,
        ) != -1L
    }

    fun deleteExercise(id: Int): Boolean {
        val db = writableDatabase
        val used = db.rawQuery(
            "SELECT (SELECT COUNT(*) FROM sets WHERE exercise_id = ?) + (SELECT COUNT(*) FROM workout_draft_sets WHERE exercise_id = ?) + (SELECT COUNT(*) FROM workout_template_sets WHERE exercise_id = ?)",
            arrayOf(id.toString(), id.toString(), id.toString()),
        ).use {
            it.moveToFirst()
            it.getInt(0) > 0
        }
        if (used) return false
        return db.delete("exercises", "id = ?", arrayOf(id.toString())) > 0
    }

    fun saveWorkout(date: String, notes: String, sets: List<DraftSet>) {
        require(sets.isNotEmpty()) { "Dodaj przynajmniej jedną serię" }
        val db = writableDatabase
        db.beginTransaction()
        try {
            val workoutId = db.insertOrThrow("workouts", null, ContentValues().apply {
                put("date", date)
                put("notes", notes)
            })
            val exerciseSetNumbers = mutableMapOf<Int, Int>()
            sets.forEach { set ->
                val setNumber = (exerciseSetNumbers[set.exerciseId] ?: 0) + 1
                exerciseSetNumbers[set.exerciseId] = setNumber
                db.insertOrThrow("sets", null, ContentValues().apply {
                    put("workout_id", workoutId)
                    put("exercise_id", set.exerciseId)
                    put("set_number", setNumber)
                    put("reps", set.reps)
                    put("weight", set.weight)
                })
            }
            db.delete("workout_draft_sets", null, null)
            db.delete("workout_draft", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun saveWorkoutDraft(date: String, notes: String, sets: List<DraftSet>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (sets.isEmpty()) {
                db.delete("workout_draft_sets", null, null)
                db.delete("workout_draft", null, null)
            } else {
                db.insertWithOnConflict(
                    "workout_draft",
                    null,
                    ContentValues().apply {
                        put("id", 1)
                        put("date", date)
                        put("notes", notes)
                    },
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
                db.delete("workout_draft_sets", null, null)
                val exerciseSetNumbers = mutableMapOf<Int, Int>()
                sets.forEach { set ->
                    val setNumber = (exerciseSetNumbers[set.exerciseId] ?: 0) + 1
                    exerciseSetNumbers[set.exerciseId] = setNumber
                    db.insertOrThrow("workout_draft_sets", null, ContentValues().apply {
                        put("exercise_id", set.exerciseId)
                        put("set_number", setNumber)
                        put("reps", set.reps)
                        put("weight", set.weight)
                    })
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun workoutDraft(): WorkoutDraft? {
        val db = readableDatabase
        val metadata = db.rawQuery("SELECT date, notes FROM workout_draft WHERE id = 1", null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) to cursor.getString(1) else null
        } ?: return null
        val sets = db.rawQuery(
            "SELECT exercise_id, reps, weight FROM workout_draft_sets ORDER BY id", null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(DraftSet(cursor.getInt(0), cursor.getInt(1), cursor.getDouble(2)))
                }
            }
        }
        return WorkoutDraft(metadata.first, metadata.second, sets)
    }

    fun workoutTemplates(): List<WorkoutTemplate> {
        val db = readableDatabase
        return db.rawQuery("SELECT id, name FROM workout_templates ORDER BY name", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getInt(0)
                    val sets = db.rawQuery(
                        "SELECT exercise_id, reps, weight FROM workout_template_sets WHERE template_id = ? ORDER BY id",
                        arrayOf(id.toString()),
                    ).use { setCursor ->
                        buildList {
                            while (setCursor.moveToNext()) {
                                add(DraftSet(setCursor.getInt(0), setCursor.getInt(1), setCursor.getDouble(2)))
                            }
                        }
                    }
                    add(WorkoutTemplate(id, cursor.getString(1), sets))
                }
            }
        }
    }

    fun saveWorkoutTemplate(name: String, sets: List<DraftSet>): Boolean {
        require(name.isNotBlank()) { "Podaj nazwę szablonu" }
        require(sets.isNotEmpty()) { "Dodaj przynajmniej jedną serię" }
        val db = writableDatabase
        db.beginTransaction()
        try {
            val templateId = db.insertWithOnConflict(
                "workout_templates",
                null,
                ContentValues().apply { put("name", name.trim()) },
                SQLiteDatabase.CONFLICT_IGNORE,
            )
            if (templateId == -1L) {
                db.setTransactionSuccessful()
                return false
            }
            val exerciseSetNumbers = mutableMapOf<Int, Int>()
            sets.forEach { set ->
                val setNumber = (exerciseSetNumbers[set.exerciseId] ?: 0) + 1
                exerciseSetNumbers[set.exerciseId] = setNumber
                db.insertOrThrow("workout_template_sets", null, ContentValues().apply {
                    put("template_id", templateId)
                    put("exercise_id", set.exerciseId)
                    put("set_number", setNumber)
                    put("reps", set.reps)
                    put("weight", set.weight)
                })
            }
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    fun deleteWorkoutTemplate(id: Int) {
        writableDatabase.delete("workout_templates", "id = ?", arrayOf(id.toString()))
    }

    fun workouts(): List<Workout> {
        val db = readableDatabase
        return db.rawQuery("SELECT id, date, notes FROM workouts ORDER BY date DESC, id DESC", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getInt(0)
                    val sets = db.rawQuery(
                        "SELECT e.id, e.name, s.reps, s.weight FROM sets s JOIN exercises e ON e.id = s.exercise_id WHERE s.workout_id = ? ORDER BY e.name, s.set_number",
                        arrayOf(id.toString()),
                    ).use { setCursor ->
                        buildList {
                            while (setCursor.moveToNext()) {
                                add(WorkoutSet(setCursor.getInt(0), setCursor.getString(1), setCursor.getInt(2), setCursor.getDouble(3)))
                            }
                        }
                    }
                    add(Workout(id, cursor.getString(1), cursor.getString(2), sets))
                }
            }
        }
    }

    fun deleteWorkout(id: Int) {
        writableDatabase.delete("workouts", "id = ?", arrayOf(id.toString()))
    }

    fun updateWorkout(id: Int, date: String, notes: String, sets: List<DraftSet>) {
        require(sets.isNotEmpty()) { "Dodaj przynajmniej jedną serię" }
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.update("workouts", ContentValues().apply {
                put("date", date)
                put("notes", notes)
            }, "id = ?", arrayOf(id.toString()))
            db.delete("sets", "workout_id = ?", arrayOf(id.toString()))
            val exerciseSetNumbers = mutableMapOf<Int, Int>()
            sets.forEach { set ->
                val setNumber = (exerciseSetNumbers[set.exerciseId] ?: 0) + 1
                exerciseSetNumbers[set.exerciseId] = setNumber
                db.insertOrThrow("sets", null, ContentValues().apply {
                    put("workout_id", id)
                    put("exercise_id", set.exerciseId)
                    put("set_number", setNumber)
                    put("reps", set.reps)
                    put("weight", set.weight)
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun progress(exerciseId: Int): List<ProgressPoint> = readableDatabase.rawQuery(
        "SELECT w.date, MAX(s.weight) FROM sets s JOIN workouts w ON w.id = s.workout_id WHERE s.exercise_id = ? GROUP BY w.date ORDER BY w.date",
        arrayOf(exerciseId.toString()),
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(ProgressPoint(cursor.getString(0), cursor.getDouble(1)))
        }
    }

    fun estimatedOneRepMaxProgress(exerciseId: Int): List<ProgressPoint> = readableDatabase.rawQuery(
        "SELECT w.date, MAX(s.weight * (1 + s.reps / 30.0)) FROM sets s JOIN workouts w ON w.id = s.workout_id WHERE s.exercise_id = ? GROUP BY w.date ORDER BY w.date",
        arrayOf(exerciseId.toString()),
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(ProgressPoint(cursor.getString(0), cursor.getDouble(1)))
        }
    }

    fun trainingVolume(): List<ProgressPoint> = readableDatabase.rawQuery(
        "SELECT w.date, SUM(s.weight * s.reps) FROM sets s JOIN workouts w ON w.id = s.workout_id GROUP BY w.id, w.date ORDER BY w.date, w.id",
        null,
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(ProgressPoint(cursor.getString(0), cursor.getDouble(1)))
        }
    }

    fun personalRecords(): List<PersonalRecord> {
        val records = linkedMapOf<Int, PersonalRecord>()
        readableDatabase.rawQuery(
            "SELECT e.id, e.name, s.weight, s.reps, w.date FROM sets s JOIN exercises e ON e.id = s.exercise_id JOIN workouts w ON w.id = s.workout_id ORDER BY (s.weight * (1 + s.reps / 30.0)) DESC",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val exerciseId = cursor.getInt(0)
                if (exerciseId !in records) {
                    val weight = cursor.getDouble(2)
                    val reps = cursor.getInt(3)
                    records[exerciseId] = PersonalRecord(
                        exerciseName = cursor.getString(1),
                        weight = weight,
                        reps = reps,
                        date = cursor.getString(4),
                        estimatedOneRepMax = weight * (1 + reps / 30.0),
                    )
                }
            }
        }
        return records.values.toList()
    }

    fun exportJson(): String {
        val db = readableDatabase
        val root = JSONObject().put("formatVersion", 1)

        root.put("exercises", JSONArray().also { array ->
            db.rawQuery("SELECT id, name, category FROM exercises ORDER BY id", null).use { cursor ->
                while (cursor.moveToNext()) {
                    array.put(JSONObject()
                        .put("id", cursor.getInt(0))
                        .put("name", cursor.getString(1))
                        .put("category", cursor.getString(2)))
                }
            }
        })
        root.put("workouts", JSONArray().also { array ->
            db.rawQuery("SELECT id, date, notes FROM workouts ORDER BY id", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getInt(0)
                    val sets = JSONArray()
                    db.rawQuery(
                        "SELECT exercise_id, reps, weight FROM sets WHERE workout_id = ? ORDER BY id",
                        arrayOf(id.toString()),
                    ).use { setCursor ->
                        while (setCursor.moveToNext()) {
                            sets.put(JSONObject()
                                .put("exerciseId", setCursor.getInt(0))
                                .put("reps", setCursor.getInt(1))
                                .put("weight", setCursor.getDouble(2)))
                        }
                    }
                    array.put(JSONObject()
                        .put("id", id)
                        .put("date", cursor.getString(1))
                        .put("notes", cursor.getString(2))
                        .put("sets", sets))
                }
            }
        })
        root.put("bodyweight", JSONArray().also { array ->
            db.rawQuery("SELECT id, date, weight, body_fat_percentage, muscle_mass_kg FROM bodyweight ORDER BY id", null).use { cursor ->
                while (cursor.moveToNext()) {
                    array.put(JSONObject()
                        .put("id", cursor.getInt(0))
                        .put("date", cursor.getString(1))
                        .put("weight", cursor.getDouble(2))
                        .put("bodyFatPercentage", if (cursor.isNull(3)) JSONObject.NULL else cursor.getDouble(3))
                        .put("muscleMassKg", if (cursor.isNull(4)) JSONObject.NULL else cursor.getDouble(4)))
                }
            }
        })
        root.put("templates", JSONArray().also { array ->
            db.rawQuery("SELECT id, name FROM workout_templates ORDER BY id", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getInt(0)
                    val sets = JSONArray()
                    db.rawQuery(
                        "SELECT exercise_id, reps, weight FROM workout_template_sets WHERE template_id = ? ORDER BY id",
                        arrayOf(id.toString()),
                    ).use { setCursor ->
                        while (setCursor.moveToNext()) {
                            sets.put(JSONObject()
                                .put("exerciseId", setCursor.getInt(0))
                                .put("reps", setCursor.getInt(1))
                                .put("weight", setCursor.getDouble(2)))
                        }
                    }
                    array.put(JSONObject().put("id", id).put("name", cursor.getString(1)).put("sets", sets))
                }
            }
        })
        val draft = db.rawQuery("SELECT date, notes FROM workout_draft WHERE id = 1", null).use { cursor ->
            if (!cursor.moveToFirst()) {
                null
            } else {
                val sets = JSONArray()
                db.rawQuery("SELECT exercise_id, reps, weight FROM workout_draft_sets ORDER BY id", null).use { setCursor ->
                    while (setCursor.moveToNext()) {
                        sets.put(JSONObject()
                            .put("exerciseId", setCursor.getInt(0))
                            .put("reps", setCursor.getInt(1))
                            .put("weight", setCursor.getDouble(2)))
                    }
                }
                JSONObject().put("date", cursor.getString(0)).put("notes", cursor.getString(1)).put("sets", sets)
            }
        }
        root.put("workoutDraft", draft ?: JSONObject.NULL)
        return root.toString(2)
    }

    fun exportCsv(): String = buildString {
        append("type,date,exercise,reps,weight_kg,body_fat_percentage,muscle_mass_kg,notes\r\n")
        workouts().forEach { workout ->
            workout.sets.forEach { set ->
                appendCsvRow(listOf("workout", workout.date, set.exerciseName, set.reps.toString(), set.weight.toString(), "", "", workout.notes))
            }
        }
        readableDatabase.rawQuery(
            "SELECT date, weight, body_fat_percentage, muscle_mass_kg FROM bodyweight ORDER BY date", null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                appendCsvRow(listOf(
                    "bodyweight",
                    cursor.getString(0),
                    "",
                    "",
                    cursor.getDouble(1).toString(),
                    if (cursor.isNull(2)) "" else cursor.getDouble(2).toString(),
                    if (cursor.isNull(3)) "" else cursor.getDouble(3).toString(),
                    "",
                ))
            }
        }
    }

    fun restoreJson(json: String) {
        val root = JSONObject(json)
        require(root.getInt("formatVersion") == 1) { "Nieobsługiwana wersja kopii zapasowej" }
        val exercises = root.getJSONArray("exercises")
        val workouts = root.getJSONArray("workouts")
        val bodyweight = root.getJSONArray("bodyweight")
        val templates = root.getJSONArray("templates")
        val draft = root.optJSONObject("workoutDraft")
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("sets", null, null)
            db.delete("workouts", null, null)
            db.delete("bodyweight", null, null)
            db.delete("workout_draft_sets", null, null)
            db.delete("workout_draft", null, null)
            db.delete("workout_template_sets", null, null)
            db.delete("workout_templates", null, null)
            db.delete("exercises", null, null)

            for (index in 0 until exercises.length()) {
                val exercise = exercises.getJSONObject(index)
                db.insertOrThrow("exercises", null, ContentValues().apply {
                    put("id", exercise.getInt("id"))
                    put("name", exercise.getString("name"))
                    put("category", exercise.getString("category"))
                })
            }
            for (index in 0 until workouts.length()) {
                val workout = workouts.getJSONObject(index)
                val id = workout.getInt("id")
                db.insertOrThrow("workouts", null, ContentValues().apply {
                    put("id", id)
                    put("date", workout.getString("date"))
                    put("notes", workout.getString("notes"))
                })
                insertImportedSets(db, "sets", "workout_id", id, workout.getJSONArray("sets"))
            }
            for (index in 0 until bodyweight.length()) {
                val entry = bodyweight.getJSONObject(index)
                db.insertOrThrow("bodyweight", null, ContentValues().apply {
                    put("id", entry.getInt("id"))
                    put("date", entry.getString("date"))
                    put("weight", entry.getDouble("weight"))
                    if (entry.isNull("bodyFatPercentage")) putNull("body_fat_percentage")
                    else put("body_fat_percentage", entry.getDouble("bodyFatPercentage"))
                    if (entry.isNull("muscleMassKg")) putNull("muscle_mass_kg")
                    else put("muscle_mass_kg", entry.getDouble("muscleMassKg"))
                })
            }
            for (index in 0 until templates.length()) {
                val template = templates.getJSONObject(index)
                val id = template.getInt("id")
                db.insertOrThrow("workout_templates", null, ContentValues().apply {
                    put("id", id)
                    put("name", template.getString("name"))
                })
                insertImportedSets(db, "workout_template_sets", "template_id", id, template.getJSONArray("sets"))
            }
            if (draft != null) {
                db.insertOrThrow("workout_draft", null, ContentValues().apply {
                    put("id", 1)
                    put("date", draft.getString("date"))
                    put("notes", draft.getString("notes"))
                })
                insertImportedSets(db, "workout_draft_sets", null, null, draft.getJSONArray("sets"))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun insertImportedSets(
        db: SQLiteDatabase,
        table: String,
        ownerColumn: String?,
        ownerId: Int?,
        sets: JSONArray,
    ) {
        val exerciseSetNumbers = mutableMapOf<Int, Int>()
        for (index in 0 until sets.length()) {
            val set = sets.getJSONObject(index)
            val exerciseId = set.getInt("exerciseId")
            val setNumber = (exerciseSetNumbers[exerciseId] ?: 0) + 1
            exerciseSetNumbers[exerciseId] = setNumber
            db.insertOrThrow(table, null, ContentValues().apply {
                if (ownerColumn != null && ownerId != null) put(ownerColumn, ownerId)
                put("exercise_id", exerciseId)
                put("set_number", setNumber)
                put("reps", set.getInt("reps"))
                put("weight", set.getDouble("weight"))
            })
        }
    }

    private fun StringBuilder.appendCsvRow(fields: List<String>) {
        append(fields.joinToString(",") { field -> "\"${field.replace("\"", "\"\"")}\"" })
        append("\r\n")
    }

    fun saveBodyweight(date: String, weight: Double, bodyFatPercentage: Double?, muscleMassKg: Double?) {
        writableDatabase.insertWithOnConflict(
            "bodyweight",
            null,
            ContentValues().apply {
                put("date", date)
                put("weight", weight)
                if (bodyFatPercentage != null) put("body_fat_percentage", bodyFatPercentage) else putNull("body_fat_percentage")
                if (muscleMassKg != null) put("muscle_mass_kg", muscleMassKg) else putNull("muscle_mass_kg")
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun bodyweight(): List<WeightEntry> = readableDatabase.rawQuery(
        "SELECT id, date, weight, body_fat_percentage, muscle_mass_kg FROM bodyweight ORDER BY date DESC LIMIT 30", null,
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(
                    WeightEntry(
                        cursor.getInt(0),
                        cursor.getString(1),
                        cursor.getDouble(2),
                        if (cursor.isNull(3)) null else cursor.getDouble(3),
                        if (cursor.isNull(4)) null else cursor.getDouble(4),
                    )
                )
            }
        }
    }

    fun deleteBodyweight(id: Int) {
        writableDatabase.delete("bodyweight", "id = ?", arrayOf(id.toString()))
    }
}
