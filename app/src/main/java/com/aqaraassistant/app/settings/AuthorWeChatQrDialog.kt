package com.aqaraassistant.app.settings

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aqaraassistant.app.AuthorContact
import com.aqaraassistant.app.R
import com.aqaraassistant.app.contact.AuthorWeChatQrSaver

@Composable
internal fun AuthorWeChatQrDialog(visible: Boolean, onDismiss: () -> Unit) {
    if (!visible) return
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(R.string.about_contact_wechat_line, AuthorContact.WECHAT_DISPLAY_NAME))
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Image(
                    painter = painterResource(R.drawable.author_wechat_qr),
                    contentDescription = stringResource(R.string.about_contact_wechat_line, AuthorContact.WECHAT_DISPLAY_NAME),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    contentScale = ContentScale.FillWidth,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val ok = AuthorWeChatQrSaver.saveQrToGallery(context)
                    if (ok) {
                        Toast.makeText(context, context.getString(R.string.about_wechat_saved_hint), Toast.LENGTH_LONG).show()
                    }
                },
            ) { Text(stringResource(R.string.about_wechat_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}