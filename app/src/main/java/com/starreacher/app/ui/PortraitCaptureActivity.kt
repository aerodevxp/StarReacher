package com.starreacher.app.ui

import com.journeyapps.barcodescanner.CaptureActivity

/**
 * The zxing scanner activity, subclassed so the manifest can give it `fullSensor` orientation.
 * The library declares its own activity as `sensorLandscape`, which forced the scanner sideways;
 * paired with `ScanOptions.setOrientationLocked(false)` this lets a barcode be scanned in portrait.
 */
class PortraitCaptureActivity : CaptureActivity()
