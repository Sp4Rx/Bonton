package com.example.domain.model

enum class GroupCategory(val label: String) {
    TRIP("Trip"),
    HOME("Flatmates"),
    EVENT("Outing"),
    COUPLE("Couple"),
    EXPEDITION("Road Trip"),
    OTHER("Other")
}

enum class GovernanceMode(val label: String) {
    COLLABORATIVE("Everyone adds bills"),
    TREASURER_LOCKED("One person manages")
}

enum class MemberRole(val label: String) {
    TREASURER("Trip Leader"),
    MEMBER("Member")
}

enum class SplitType(val label: String) {
    EQUAL("Equally"),
    EXACT("Exact ₹"),
    PERCENT("Percent"),
    SHARES("By Shares")
}

enum class ExpenseCategory(val label: String) {
    FOOD("Food & Chai"),
    TRANSPORT("Cab / Fuel"),
    STAY("Hotel / Stay"),
    GROCERIES("Groceries"),
    ENTERTAINMENT("Tickets & Fun"),
    UTILITIES("Rent & Bills"),
    GEAR("Shopping"),
    OTHER("Other")
}

enum class SettlementMethod(val label: String) {
    DIGITAL("UPI (GPay / PhonePe)"),
    CASH("Cash"),
    BANK("Bank Transfer"),
    OTHER("Other")
}

enum class SyncTransportType(val label: String) {
    WIFI_DIRECT("Fast Nearby"),
    BLUETOOTH_RFCOMM("Bluetooth"),
    LOCAL_NSD("Same Hotspot"),
    DELTA_SNAPSHOT("Share Code"),
    CLOUDFLARE_EDGE("Online Backup")
}

enum class ConflictResolutionReason(val label: String) {
    HLC_HIGHER("Latest edit kept"),
    TREASURER_AUTHORITY("Group Leader kept")
}

enum class ThemeMode(val label: String) {
    SYSTEM("Auto"),
    LIGHT("Daylight"),
    DARK("Dark")
}

enum class LedgerEntityType {
    GROUP,
    MEMBER,
    EXPENSE,
    SETTLEMENT
}

enum class LedgerOpType {
    UPSERT,
    DELETE
}
