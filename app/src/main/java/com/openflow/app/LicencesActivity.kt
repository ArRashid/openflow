package com.openflow.app

class LicencesActivity : ScreenActivity() {

    override val screenTitle = R.string.licences

    override fun build() {
        text(assets.open("notice.txt").bufferedReader().use { it.readText() })
    }
}
