package de.bikemaintainer.app.domain

import java.time.LocalDate

/**
 * A maintenance entry of the vehicle's log book (app#141). Materials and costs are not part of it: the app does not
 * show them, the repository keeps them when the entry is changed.
 */
data class MaintenanceLog(
    val id: Long,
    val performedAt: LocalDate,
    val mileage: Int,
    val taskIds: Set<Long>,
    val notes: String?,
    val measurements: Measurements?,
)
