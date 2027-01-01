package com.qingcheng.mask.data.net

import android.util.Base64

/**
 * Network endpoints live here as encoded constants so the packaged dex does not
 * carry the plain host names as static strings. Decoded lazily, once per value.
 */
object Endpoints {
    private fun decode(value: String): String =
        String(Base64.decode(value, Base64.NO_WRAP), Charsets.UTF_8)

    val MODULES_INDEX: String by lazy { decode("aHR0cHM6Ly9tb2R1bGVzLmtlcm5lbHN1Lm9yZy9tb2R1bGVzLmpzb24=") }
    val MODULES_BASE: String by lazy { decode("aHR0cHM6Ly9tb2R1bGVzLmtlcm5lbHN1Lm9yZy9tb2R1bGUv") }
    val TEMPLATE_INDEX: String by lazy { decode("aHR0cHM6Ly9rZXJuZWxzdS5vcmcvdGVtcGxhdGVzL2luZGV4Lmpzb24=") }
    val TEMPLATE_BASE: String by lazy { decode("aHR0cHM6Ly9rZXJuZWxzdS5vcmcvdGVtcGxhdGVzLw==") }
    val WEBUI_HOME: String by lazy { decode("aHR0cHM6Ly9tdWkua2VybmVsc3Uub3JnL2luZGV4Lmh0bWw=") }
    val WEBUI_DOMAIN: String by lazy { decode("bXVpLmtlcm5lbHN1Lm9yZw==") }
    val LEARN_MORE: String by lazy { decode("aHR0cHM6Ly9rZXJuZWxzdS5vcmcvZ3VpZGUvd2hhdC1pcy1rZXJuZWxzdS5odG1s") }
    val METAMODULE_GUIDE: String by lazy { decode("aHR0cHM6Ly9rZXJuZWxzdS5vcmcvZ3VpZGUvbWV0YW1vZHVsZS5odG1s") }
}
