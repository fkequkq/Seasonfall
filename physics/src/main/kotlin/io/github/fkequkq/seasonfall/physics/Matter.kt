package io.github.fkequkq.seasonfall.physics

/** What falls: sizes in dp, speeds in dp/s. */
class Matter(
    /** Smallest and largest radius of far, middle and near pieces. */
    @JvmField val sizes: FloatArray,
    /** Number of pieces relative to snowflakes. */
    @JvmField val amount: Float,
    @JvmField val fall: Float,
    @JvmField val fallBySize: Float,
    /** Speed of swinging from side to side while falling. */
    @JvmField val sway: Float,
    /** Snow falls off as clods that burst; petals and leaves come off one by one. */
    @JvmField val lumps: Boolean,
    /** Falling speed of single pieces that lost their support. */
    @JvmField val looseFall: Float = 0f,
    /** Largest area in dp² that leaves an object as one falling piece. */
    @JvmField val pieceArea: Float = 120f,
    /** Nothing falls; fireflies live on the objects instead. */
    @JvmField val flies: Boolean = false,
) {
    companion object {
        @JvmField val SNOW = Matter(floatArrayOf(0.8f, 1.4f, 1.4f, 2.4f, 2.4f, 3.7f), 1f, 24f, 17f, 0f, lumps = true)
        @JvmField val PETALS = Matter(floatArrayOf(2f, 2.8f, 3f, 4f, 4f, 5.2f), 0.45f, 36f, 4f, 24f, lumps = false, looseFall = 95f, pieceArea = 60f)
        @JvmField val LEAVES = Matter(floatArrayOf(2.6f, 3.6f, 4f, 5.2f, 5.2f, 6.8f), 0.33f, 38f, 4f, 32f, lumps = false, looseFall = 110f, pieceArea = 85f)
        @JvmField val FIREFLIES = Matter(FloatArray(6) { 1f }, 0f, 20f, 0f, 0f, lumps = false, flies = true)
    }
}
