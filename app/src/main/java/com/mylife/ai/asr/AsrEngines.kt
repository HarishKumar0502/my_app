package com.mylife.ai.asr

import android.content.Context
import com.mylife.ai.models.ModelKind
import com.mylife.ai.models.ModelStore

/** An engine whose model file is downloaded separately (never inside the APK). */
interface ModelBackedEngine : AsrEngine {
    val model: ModelKind
}

/** Every offline engine the speech test compares. */
object AsrEngines {
    fun all(context: Context, @Suppress("UNUSED_PARAMETER") models: ModelStore): List<AsrEngine> = listOf(
        AndroidOnDeviceEngine(context),
    )
}
