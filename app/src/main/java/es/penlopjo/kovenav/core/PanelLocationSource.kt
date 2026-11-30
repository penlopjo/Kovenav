package es.penlopjo.kovenav.core

internal object PanelLocationSource {
    fun useNavigation(guiding: Boolean, osmRiding: Boolean, navigationFeedAvailable: Boolean): Boolean =
        guiding && !osmRiding && navigationFeedAvailable
}
