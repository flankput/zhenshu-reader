package com.yueye.reader

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.yueye.reader.ui.YueyeApp
import coil.Coil
import coil.decode.SvgDecoder

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Coil.setImageLoader(coil.ImageLoader.Builder(this).components { add(SvgDecoder.Factory()) }.build())
        setContent { YueyeApp() }
    }
}
