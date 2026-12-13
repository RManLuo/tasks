package org.tasks

import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import org.tasks.di.Platform
import org.tasks.di.platform

internal object ReminderBrand {
    const val name = "MicroReminder"
    val desktopName get() = if (platform() == Platform.WINDOWS) name else "Tasks.org"
    val icon: BufferedImage by lazy {
        ImageIO.read(checkNotNull(javaClass.getResource("/tasks-tray.png")))
    }
}
