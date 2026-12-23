package com.qcomtoolbox.calques

import android.app.Application
import com.qcomtoolbox.calques.data.Exporter
import com.qcomtoolbox.calques.data.ProjectRepository
import com.qcomtoolbox.calques.psd.PsdBridge
import com.qcomtoolbox.calques.render.FontLibrary
import com.qcomtoolbox.calques.render.LayerRenderer
import java.io.File

class CalquesApp : Application() {
    val renderer by lazy { LayerRenderer(FontLibrary(this)) }
    val projects by lazy { ProjectRepository(File(filesDir, "projects"), renderer) }
    val psd by lazy { PsdBridge(renderer, cacheDir) }
    val exporter by lazy { Exporter(this, renderer, psd) }
}
