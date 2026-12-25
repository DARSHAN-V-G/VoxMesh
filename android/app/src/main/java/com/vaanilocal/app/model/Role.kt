package com.vaanilocal.app.model

enum class Role(val code: String, val srcLang: String, val tgtLang: String, val displayName: String) {
    EN(code = "EN", srcLang = "en", tgtLang = "hi", displayName = "I speak English"),
    HI(code = "HI", srcLang = "hi", tgtLang = "en", displayName = "I speak Hindi")
}
