package com.quillandcell.bitden.settings

/** Pure rule behind [Entitlements.isPro] (unit-tested): a debug override counts only in debug builds. */
fun effectivePro(debugOverride: Boolean?, allowDebugOverride: Boolean, paidUpfront: Boolean, purchased: Boolean): Boolean =
    (if (allowDebugOverride) debugOverride else null) ?: (paidUpfront || purchased)
