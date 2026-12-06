package com.heysada.rafiq.net

import platform.Foundation.NSBundle

public actual fun hostAppId(): String? = NSBundle.mainBundle.bundleIdentifier
