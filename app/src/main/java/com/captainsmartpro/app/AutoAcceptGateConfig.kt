package com.captainsmartpro.app

object AutoAcceptGateConfig {
    @Volatile var isPlanActive: Boolean = false
    @Volatile var autoAcceptEnabled: Boolean = false
    @Volatile var ttsEnabled: Boolean = true
    @Volatile var maxPickupKm: Double = 50.0
    @Volatile var maxDropKm: Double = 100.0
    @Volatile var minFareRupees: Int = 50
    @Volatile var parcelOnlyMode: Boolean = false
}
