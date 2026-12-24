package com.obscura.browser

object Trackers {

    private val hosts = setOf(
        "doubleclick.net", "google-analytics.com", "googletagmanager.com",
        "googlesyndication.com", "googleadservices.com", "adservice.google.com",
        "2mdn.net", "scorecardresearch.com", "quantserve.com", "criteo.com",
        "criteo.net", "taboola.com", "outbrain.com", "adsrvr.org",
        "rubiconproject.com", "pubmatic.com", "openx.net", "appnexus.com",
        "adnxs.com", "casalemedia.com", "33across.com", "smartadserver.com",
        "adform.net", "teads.tv", "spotxchange.com", "spotx.tv", "1rx.io",
        "agkn.com", "bluekai.com", "demdex.net", "everesttech.net", "krxd.net",
        "tapad.com", "adsymptotic.com", "turn.com", "mathtag.com", "ml314.com",
        "exelator.com", "bidswitch.net", "ipredictive.com", "rlcdn.com",
        "liadm.com", "id5-sync.com", "amazon-adsystem.com", "media.net",
        "sonobi.com", "sovrn.com", "indexww.com", "districtm.io", "emxdgt.com",
        "gammassp.com", "3lift.com", "triplelift.com", "yieldmo.com",
        "sharethrough.com", "gumgum.com", "imrworldwide.com", "nielsen.com",
        "comscore.com", "adsafeprotected.com", "moatads.com", "doubleverify.com",
        "hotjar.com", "mixpanel.com", "segment.io", "segment.com",
        "amplitude.com", "heapanalytics.com", "fullstory.com", "mouseflow.com",
        "clarity.ms", "nr-data.net", "newrelic.com", "branch.io",
        "appsflyer.com", "adjust.com", "kochava.com", "applovin.com",
        "inmobi.com", "chartboost.com", "vungle.com", "ironsrc.com",
        "mopub.com", "unityads.unity3d.com", "yieldlab.net", "zemanta.com",
    )

    fun isTracker(host: String?): Boolean {
        val value = host?.lowercase() ?: return false
        if (value.isEmpty()) return false
        if (hosts.contains(value)) return true
        return hosts.any { value.endsWith(".$it") }
    }
}
