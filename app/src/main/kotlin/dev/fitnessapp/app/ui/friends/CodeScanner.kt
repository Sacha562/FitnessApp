package dev.fitnessapp.app.ui.friends

import android.content.Context
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/** What came of one scan. */
sealed interface ScanResult {
    data class Read(val text: String) : ScanResult

    /** The person closed the scanner. */
    data object Cancelled : ScanResult

    /** Google Play services is missing, or has not downloaded the scanner yet. */
    data object NotReady : ScanResult
}

/** Reads a QR code; behind an interface for tests. */
interface CodeScanner {
    /** Called when the page opens, so that the scanner is there by the time it is needed. */
    fun prepare()

    suspend fun scan(): ScanResult
}

/**
 * Google's code scanner (TOGETHER 7.4): a screen of Google Play services, which therefore needs no camera permission of
 * this app. Play services downloads it on first use, because this app is not installed from the Play Store.
 */
class GoogleCodeScanner(private val context: Context) : CodeScanner {
    private val scanner by lazy {
        GmsBarcodeScanning.getClient(
            context, GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).enableAutoZoom().build(),
        )
    }

    override fun prepare() {
        ModuleInstall.getClient(context).installModules(ModuleInstallRequest.newBuilder().addApi(scanner).build())
    }

    override suspend fun scan(): ScanResult = suspendCancellableCoroutine { cont ->
        scanner.startScan()
            .addOnSuccessListener { code -> cont.resume(code.rawValue?.let(ScanResult::Read) ?: ScanResult.Cancelled) }
            .addOnCanceledListener { cont.resume(ScanResult.Cancelled) }
            .addOnFailureListener { cont.resume(ScanResult.NotReady) }
    }
}
