package es.penlopjo.kovenav.core

object AndroidAutoPaintRules {
    fun useAuto(enabled: Boolean, state: String?, hasFrame: Boolean): Boolean =
        enabled && state == "decoding" && hasFrame

    fun paintMap(mapDirty: Boolean, autoWasDisplayed: Boolean): Boolean =
        mapDirty || autoWasDisplayed
}
