package dev.visualpakku.core.share

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a mod's declared license means for sharing it: open only when every part is an open license. */
class ShareLicenseTest {
    private fun open(l: String?) = ShareLicense.classify(l) is Sharing.OpenLicense

    @Test fun `open licenses, as SPDX ids and spelled out`() {
        listOf(
            "MIT", "mit", "MIT License", "The MIT License (MIT)", "Expat",
            "Apache-2.0", "Apache 2.0", "Apache License 2.0", "Apache License, Version 2.0", "apache2",
            "BSD-3-Clause", "BSD 2-Clause", "0BSD", "BSD",
            "MPL-2.0", "Mozilla Public License 2.0",
            "LGPL-3.0", "LGPLv3", "LGPL-2.1-only", "GNU Lesser General Public License v3.0",
            "GPL-3.0", "GPL-3.0-or-later", "GPLv3", "GNU GPL v3", "GNU General Public License v3.0", "GPL-2.0+",
            "AGPL-3.0", "AGPL-3.0-only", "GNU Affero General Public License v3",
            "CC0-1.0", "CC0", "Public Domain", "Unlicense", "The Unlicense",
            "CC-BY-4.0", "CC BY 4.0", "CC-BY-SA-4.0", "Creative Commons Attribution 4.0 International",
            "Zlib", "zlib/libpng", "ISC", "EUPL-1.2",
            "MIT OR Apache-2.0", "MIT AND CC0-1.0", "GPL-3.0 WITH Classpath-exception-2.0",
        ).forEach { assertTrue(open(it), "open: $it") }
    }

    @Test fun `everything else isn't shareable`() {
        listOf(
            null, "", "   ", "All Rights Reserved", "all rights reserved", "ARR", "Custom", "custom license", "Proprietary",
            "See GitHub", "https://example.invalid/license", "MIT (code), All Rights Reserved (assets)",
            "MIT AND All Rights Reserved", "CC-BY-NC-4.0", "CC BY-NC-SA 4.0", "CC-BY-ND", "Unlicensed", "No license",
            "Mojang EULA", "LicenseRef-Custom", "GPL-3.0 and assets ARR",
        ).forEach { assertTrue(!open(it), "not shareable: $it") }
    }

    @Test fun `an author who opted out on CurseForge wins over the license`() {
        val s = ShareLicense.classify("MIT", allowDistribution = false)
        assertEquals(Sharing.NotShareable("MIT", optedOut = true), s)
        assertTrue(open("MIT") && ShareLicense.classify("MIT", allowDistribution = true) is Sharing.OpenLicense)
    }

    @Test fun `the wording quotes what the mod states`() {
        dev.visualpakku.core.i18n.CoreLanguage.german = false
        assertEquals("According to its own information (license: All Rights Reserved), this mod doesn't allow sharing.",
            ShareLicense.classify("All Rights Reserved").label)
        assertEquals("open license (MIT)", ShareLicense.classify("MIT").label)
    }
}
