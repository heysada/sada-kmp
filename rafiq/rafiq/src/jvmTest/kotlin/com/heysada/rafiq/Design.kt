package com.heysada.rafiq

import ui.view.Bundle
import java.io.File

/** The design seed's bundle (sdk/ui/fixtures) as the API sends it to an app with no layers of its own. */
internal val SEED_JSON: String by lazy { File(System.getProperty("ui.fixtures"), "bundle.json").readText() }

/** [SEED_JSON] read: what the screens draw with in these tests. */
internal val SEED: Bundle by lazy { Bundle.parse(SEED_JSON) }
