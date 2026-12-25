package com.snowtouch.probe

import com.snowtouch.physics.Matter

enum class Season(val label: String, val matter: Matter, val art: PieceArt?) {
    SPRING("春花", Matter.PETALS, PetalArt),
    SUMMER("夏萤", Matter.FIREFLIES, null),
    AUTUMN("秋叶", Matter.LEAVES, AutumnArt),
    WINTER("冬雪", Matter.SNOW, null),
}
