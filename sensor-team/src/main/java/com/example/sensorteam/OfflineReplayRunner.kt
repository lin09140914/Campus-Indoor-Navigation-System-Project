package com.example.sensorteam

import android.content.Context
import com.example.fingerprintlocalization.PositionResult
import java.io.File

internal typealias OfflineReplayRunner = suspend (Context, String, File) -> PositionResult
