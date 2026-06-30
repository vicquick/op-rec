package com.oprec.model

/** A recorded take. Mirrors the prototype's data; real takes come from the file pipeline later. */
data class Take(
    val id: Int,
    val name: String,
    val idStr: String,
    val dur: String,
    val sec: Int,
    val mastered: Boolean,
    val lufs: Float?,
    val date: String,
    val inL: Float,
    val inT: Float,
    val seed: Int,
)

val sampleTakes = listOf(
    Take(14, "shimmer", "014", "0:18", 18, true, -9.0f, "06·30", -19.3f, -3.8f, 7),
    Take(13, "latenight", "013", "1:42", 102, true, -9.0f, "06·30", -21.0f, -5.1f, 3),
    Take(12, "hat-loop", "012", "0:06", 6, false, null, "06·29", -17.4f, -2.2f, 9),
    Take(11, "chord-stab", "011", "0:24", 24, true, -7.0f, "06·29", -18.1f, -3.0f, 5),
    Take(10, "sub-test", "010", "0:48", 48, false, null, "06·28", -23.5f, -6.4f, 2),
    Take(9, "vox-take2", "009", "2:15", 135, true, -9.0f, "06·27", -20.2f, -4.4f, 8),
    Take(8, "bounce-a", "008", "0:33", 33, false, null, "06·26", -16.9f, -1.9f, 4),
    Take(7, "warmup", "007", "3:04", 184, true, -16.0f, "06·25", -22.7f, -7.0f, 6),
)
