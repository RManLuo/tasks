package org.tasks.di

internal fun useReminderHome(platform: Platform, previewOverride: String?): Boolean =
    platform == Platform.WINDOWS && previewOverride != "0"
