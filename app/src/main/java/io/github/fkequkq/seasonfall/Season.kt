package io.github.fkequkq.seasonfall

import io.github.fkequkq.seasonfall.physics.Matter
import java.time.LocalDate

/** [term] is the solar term that begins the season. */
enum class Season(val label: String, val term: String, val matter: Matter, val art: PieceArt?) {
    SPRING("春花", "立春", Matter.PETALS, PetalArt),
    SUMMER("夏萤", "立夏", Matter.FIREFLIES, null),
    AUTUMN("秋叶", "立秋", Matter.LEAVES, AutumnArt),
    WINTER("冬雪", "立冬", Matter.SNOW, null);

    companion object {
        fun today() = SolarTerms.season(LocalDate.now())
    }
}
