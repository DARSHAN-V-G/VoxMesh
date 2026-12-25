package com.vaanilocal.app.model

enum class CallState {
    IDLE,
    CONNECTING_SIG,
    WAITING_PEER,
    ICE_NEGOTIATING,
    CONNECTED,
    RECONNECTING,
    ENDED
}
