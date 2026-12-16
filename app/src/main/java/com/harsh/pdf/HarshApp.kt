package com.harsh.pdf

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class HarshApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
    }
}
