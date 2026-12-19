package com.jarves.mh.codebridge.browser

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarves.mh.R
import com.jarves.mh.codebridge.settings.CodeBridgeSettings
import java.io.File

/**
 * Launcher only. The DeepSeek WebView itself lives in
 * [DeepSeekBrowserActivity] (plain Android Views, no Compose host), which is
 * the environment Ahmed's 1217 test proved renders DeepSeek sign-in.
 */
@Composable
fun CodeBridgeBrowserScreen(
    projectId: String,
    projectName: String,
    projectRoot: File,
    settings: CodeBridgeSettings,
    onSettingsChanged: (CodeBridgeSettings) -> Unit,
    onCaptured: (String) -> Unit,
    onExpandedChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data
                ?.getStringExtra(DeepSeekBrowserActivityPolicy.EXTRA_CAPTURED_TEXT)
                ?.takeIf { it.isNotBlank() }
                ?.let(onCaptured)
        }
    }
    Column(
        modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(R.string.codebridge_deepseek_browser_title),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp,
                )
                Text(
                    stringResource(R.string.codebridge_deepseek_browser_help),
                    fontSize = 14.sp,
                )
                Button(onClick = {
                    launcher.launch(
                        Intent(context, DeepSeekBrowserActivity::class.java)
                            .putExtra(
                                DeepSeekBrowserActivityPolicy.EXTRA_PROJECT_ID, projectId,
                            )
                            .putExtra(
                                DeepSeekBrowserActivityPolicy.EXTRA_PROJECT_NAME, projectName,
                            )
                            .putExtra(
                                DeepSeekBrowserActivityPolicy.EXTRA_PROJECT_ROOT,
                                projectRoot.absolutePath,
                            ),
                    )
                }) {
                    Text(stringResource(R.string.codebridge_deepseek_browser_open))
                }
                OutlinedButton(onClick = {
                    context.startActivity(
                        Intent(context, DeepSeekPlainWebViewTestActivity::class.java),
                    )
                }) {
                    Text(stringResource(R.string.codebridge_deepseek_plain_test_open))
                }
            }
        }
    }
}
