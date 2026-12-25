package io.github.fkequkq.seasonfall.physics

/** Live-tunable parameters. Lengths are in dp, speeds in dp/s. */
class SnowConfig {
    @JvmField var matter = Matter.SNOW
    @JvmField var flakeCount = 130
    @JvmField var sizeScale = 1f
    @JvmField var speedScale = 1f
    @JvmField var wind = 8f
    @JvmField var turbulence = 1f
    @JvmField var accumulate = true
    /** Settled area per unit of flake area. */
    @JvmField var accumulationRate = 0.5f
    @JvmField var maxThickness = 14f
    /** Scales the angle of repose and the resistance to shaking. */
    @JvmField var stability = 1f
    @JvmField var sweepRadius = 22f
}
