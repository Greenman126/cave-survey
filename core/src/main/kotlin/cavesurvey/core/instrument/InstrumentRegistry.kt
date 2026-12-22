package cavesurvey.core.instrument

import java.util.UUID

/**
 * Picks the driver for a device from the name it advertises, or the service it advertises
 * when it sends no name. Adding an instrument means adding one [Kind] here and its driver.
 */
object InstrumentRegistry {
    class Kind(
        val label: String,
        val matches: (name: String?, services: List<UUID>) -> Boolean,
        val make: (name: String, link: GattLink, host: InstrumentHost, loop: DriverLoop) -> InstrumentDriver,
    )

    val BRIC4 = Kind(
        label = "BRIC4",
        matches = { name, services ->
            name?.startsWith(Bric4.NAME_PREFIX) == true ||
                // No name in the advert: the BRIC4 measurement service is enough.
                (name.isNullOrBlank() && Bric4.MEAS_SERVICE in services)
        },
        make = { name, link, host, loop -> Bric4Driver(name, link, host, loop) },
    )

    /** The DistoX X310 (classic Bluetooth) comes next, then DistoX BLE, Cavway and SAP. */
    val kinds: List<Kind> = listOf(BRIC4)

    fun identify(name: String?, services: List<UUID> = emptyList()): Kind? =
        kinds.firstOrNull { it.matches(name, services) }
}
