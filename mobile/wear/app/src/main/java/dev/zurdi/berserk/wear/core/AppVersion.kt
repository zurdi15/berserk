package dev.zurdi.berserk.wear.core

/** X.Y.Z comparable; lo que no lo sea (las compilaciones "dev") no se actualiza nunca */
data class AppVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion): Int =
        compareValuesBy(this, other, AppVersion::major, AppVersion::minor, AppVersion::patch)

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val PATTERN = Regex("""v?(\d{1,4})\.(\d{1,4})\.(\d{1,4})""")

        fun parse(text: String): AppVersion? =
            PATTERN.matchEntire(text.trim())?.destructured?.let { (a, b, c) -> AppVersion(a.toInt(), b.toInt(), c.toInt()) }

        fun isNewer(candidate: String, current: String): Boolean {
            val new = parse(candidate) ?: return false
            val now = parse(current) ?: return false
            return new > now
        }
    }
}
