package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.kove.RemoteControlManager

internal enum class AutoRemoteAction { VOLUME, PREVIOUS, NEXT, SELECT, OTHER }

internal fun autoRemoteAction(key: RemoteControlManager.Key): AutoRemoteAction = when (key) {
    RemoteControlManager.Key.UP, RemoteControlManager.Key.DOWN -> AutoRemoteAction.VOLUME
    RemoteControlManager.Key.LEFT -> AutoRemoteAction.PREVIOUS
    RemoteControlManager.Key.RIGHT -> AutoRemoteAction.NEXT
    RemoteControlManager.Key.CENTER -> AutoRemoteAction.SELECT
    RemoteControlManager.Key.POWER -> AutoRemoteAction.OTHER
}
