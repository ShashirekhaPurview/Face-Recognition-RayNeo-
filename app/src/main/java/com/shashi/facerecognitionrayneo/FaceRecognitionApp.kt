package com.shashi.facerecognitionrayneo

import android.app.Application
import com.ffalcon.mercury.android.sdk.MercurySDK

class FaceRecognitionApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // This initializes the SDK before any Activity is created
        MercurySDK.init(this)
    }
}