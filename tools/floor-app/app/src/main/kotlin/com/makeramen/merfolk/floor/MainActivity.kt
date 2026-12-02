package com.makeramen.merfolk.floor

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.makeramen.merfolk.android.MermaidView
import com.makeramen.merfolk.compose.Mermaid

/** One diagram drawn by Mermaid() (Compose) and one by MermaidView (Views), each logging taps. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Column(
                Modifier.fillMaxSize().background(Color.White).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            ) {
                BasicText("Mermaid() (Compose)")
                Mermaid(
                    FLOWCHART,
                    modifier = Modifier.fillMaxWidth(),
                    onTap = { Log.i(TAG, "Compose tap ${it.id}") },
                )
                BasicText("MermaidView (Views)", Modifier.padding(top = 24.dp))
                AndroidView(
                    factory = { context ->
                        MermaidView(context).apply {
                            onTap = { Log.i(TAG, "View tap ${it.id}") }
                            setSource(SEQUENCE)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    private companion object {
        const val TAG = "MerfolkFloor"
        val FLOWCHART = """
            flowchart TD
                A[Start] --> B{Is it working?}
                B -->|Yes| C([Ship it])
                B -->|No| D(Fix it)
        """.trimIndent()
        val SEQUENCE = """
            sequenceDiagram
                Alice->>Bob: Hello Bob
                Bob-->>Alice: Hi Alice
        """.trimIndent()
    }
}
