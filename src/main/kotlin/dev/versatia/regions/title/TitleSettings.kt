package dev.versatia.regions.title

import dev.versatia.config.Value
import dev.versatia.di.LocalBean
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** The `title` keys of config.yml, read at start and at every reload. */
@LocalBean
internal class TitleSettings {
    /** Whether the names of the regions show on the screen of a player coming into them. */
    @Value("title.enabled")
    var enabled = true

    @Value("title.fade-in")
    var fadeIn = 500.milliseconds

    @Value("title.stay")
    var stay: Duration = 2.seconds

    @Value("title.fade-out")
    var fadeOut: Duration = 1.seconds
}
