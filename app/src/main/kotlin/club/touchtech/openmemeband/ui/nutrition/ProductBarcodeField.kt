package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text

/** Opening/cancelling the scanner never opens search, resets the form or saves a product. */
@Composable
internal fun ProductBarcodeField(barcode: String, busy: Boolean, duplicate: FoodProduct?, onChange: (String) -> Unit) {
    var scanning by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    NutritionField(
        stringResource(R.string.nutrition_barcode), barcode, keyboard = KeyboardType.Number,
        trailing = {
            IconButton(onClick = { keyboard?.hide(); scanning = true }, enabled = !busy) {
                Icon(painterResource(R.drawable.ic_barcode), stringResource(R.string.nutrition_scan_camera),
                    tint = if (busy) Omb.colors.textSecondary else Omb.colors.primary)
            }
        },
        onChange = { onChange(it.filter { char -> char in '0'..'9' }.take(32)) },
    )
    duplicate?.let {
        Text(stringResource(R.string.nutrition_product_barcode_duplicate, it.name), style = Omb.text.rowSub, color = Omb.colors.error)
    }
    if (scanning) OmbSheet(onDismiss = { scanning = false }) {
        LiveBarcodeScanner(
            onResult = { code ->
                if (scanning) {
                    scanning = false
                    // Camera callbacks contain an exact validated GTIN. Never fetch metadata or auto-save.
                    onChange(code)
                }
            },
            onDismiss = { scanning = false },
        )
    }
}
