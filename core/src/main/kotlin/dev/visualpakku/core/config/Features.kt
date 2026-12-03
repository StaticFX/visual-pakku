package dev.visualpakku.core.config

/**
 * Features that are built but not shown yet. Turn one on with an environment variable
 * (`VISUALPAKKU_STUDIO=1`) or a system property (`-Dvisualpakku.studio=true`).
 */
object Features {
    /** Studio: the modpack maker's workspace (projects, modules, releases). Parked for now. */
    val studio: Boolean = flag("studio")

    private fun flag(name: String): Boolean {
        val v = System.getenv("VISUALPAKKU_${name.uppercase()}") ?: System.getProperty("visualpakku.$name") ?: return false
        return v.trim().lowercase() in setOf("1", "true", "yes", "on")
    }
}
