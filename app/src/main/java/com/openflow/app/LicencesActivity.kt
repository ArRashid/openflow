package com.openflow.app

class LicencesActivity : ScreenActivity() {

    override val screenTitle = R.string.licences

    override fun build() {
        val notice = assets.open("notice.txt").bufferedReader().use { it.readText() }
        card { text(notice).setTextIsSelectable(true) }
    }
}
