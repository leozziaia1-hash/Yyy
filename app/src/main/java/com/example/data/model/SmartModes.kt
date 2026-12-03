package com.example.data.model

enum class SmartMode(
    val title: String,
    val subtitle: String,
    val recommendedPresetId: Long,
    val enableLaser: Boolean,
    val enableSpotlight: Boolean,
    val mappings: List<Pair<InputTrigger, MappedAction>>,
) {
    OFFICE(
        title = "Oficina y Web",
        subtitle = "Flecha precisa, botón atrás y desplazamiento cómodo",
        recommendedPresetId = 1L,
        enableLaser = false,
        enableSpotlight = false,
        mappings = listOf(
            InputTrigger.SIDE_BACK to MappedAction.GLOBAL_BACK,
            InputTrigger.SIDE_FORWARD to MappedAction.GLOBAL_RECENTS,
            InputTrigger.MIDDLE_CLICK to MappedAction.GLOBAL_HOME,
            InputTrigger.GESTURE_SWIPE_UP to MappedAction.CUSTOM_SWIPE_UP,
            InputTrigger.GESTURE_SWIPE_DOWN to MappedAction.CUSTOM_SWIPE_DOWN,
        ),
    ),
    PRESENTATION(
        title = "Presentación",
        subtitle = "Puntero láser brillante, foco y paso de diapositivas",
        recommendedPresetId = 4L,
        enableLaser = true,
        enableSpotlight = true,
        mappings = listOf(
            InputTrigger.SIDE_BACK to MappedAction.CUSTOM_SWIPE_UP,
            InputTrigger.SIDE_FORWARD to MappedAction.CUSTOM_SWIPE_DOWN,
            InputTrigger.MIDDLE_CLICK to MappedAction.TOGGLE_SPOTLIGHT,
            InputTrigger.GESTURE_SWIPE_LEFT to MappedAction.GLOBAL_BACK,
        ),
    ),
    SOFA_MEDIA(
        title = "Sofá y Multimedia",
        subtitle = "Pausa vídeos con la rueda y sube o baja el volumen",
        recommendedPresetId = 5L,
        enableLaser = false,
        enableSpotlight = false,
        mappings = listOf(
            InputTrigger.MIDDLE_CLICK to MappedAction.MEDIA_PLAY_PAUSE,
            InputTrigger.SIDE_FORWARD to MappedAction.VOLUME_UP,
            InputTrigger.SIDE_BACK to MappedAction.VOLUME_DOWN,
            InputTrigger.GESTURE_SWIPE_LEFT to MappedAction.GLOBAL_BACK,
            InputTrigger.GESTURE_SWIPE_UP to MappedAction.GLOBAL_HOME,
        ),
    ),
    HIGH_VISIBILITY(
        title = "Visibilidad Grande",
        subtitle = "Puntero grande de alto contraste fácil de encontrar",
        recommendedPresetId = 5L,
        enableLaser = false,
        enableSpotlight = false,
        mappings = listOf(
            InputTrigger.SIDE_BACK to MappedAction.GLOBAL_BACK,
            InputTrigger.MIDDLE_CLICK to MappedAction.NOTIFICATIONS_SHADE,
            InputTrigger.GESTURE_SWIPE_DOWN to MappedAction.SCROLL_PAGE_TOP,
        ),
    ),
}
