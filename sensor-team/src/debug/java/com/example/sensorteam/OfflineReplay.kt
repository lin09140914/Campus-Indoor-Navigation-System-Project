package com.example.sensorteam

import android.util.Log
import com.example.fingerprintlocalization.PositionTraceReplay

internal val offlineReplay: OfflineReplayRunner? = { context, csv, directory ->
    PositionTraceReplay.forOfflineTest(context, csv, directory) {
        Log.e("SensorTeam", "Could not save offline positioning CSV", it)
    }.getCurrentPosition()
}
