package de.bikemaintainer.app.ui.logmaintenance

import androidx.lifecycle.SavedStateHandle
import de.bikemaintainer.app.domain.AppError
import de.bikemaintainer.app.domain.MaintenanceLog
import de.bikemaintainer.app.domain.MaintenanceTask
import de.bikemaintainer.app.domain.Measured
import de.bikemaintainer.app.domain.Measurements
import de.bikemaintainer.app.domain.Outcome
import de.bikemaintainer.app.domain.TaskStatus
import de.bikemaintainer.app.domain.TireMeasurement
import de.bikemaintainer.app.domain.Vehicle
import de.bikemaintainer.app.domain.VehicleType
import de.bikemaintainer.app.ui.FakeMaintenanceRepository
import de.bikemaintainer.app.ui.FakeMeasurementRepository
import de.bikemaintainer.app.ui.FakeVehicleRepository
import de.bikemaintainer.app.ui.MainDispatcherRule
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The form changing or deleting an entry of the log book (app#141). */
class EditLogViewModelTest {
    @get:Rule val mainRule = MainDispatcherRule()

    private val vehicles = FakeVehicleRepository()
    private val maintenance = FakeMaintenanceRepository()
    private val measurements = FakeMeasurementRepository()
    private val today = LocalDate.of(2026, 12, 7)
    private val vehicle = Vehicle(3, "Africa Twin", VehicleType.MOTORCYCLE, null, null, 2020, LocalDate.of(2020, 5, 1), 24500)

    private fun task(id: Long, active: Boolean = true) =
        MaintenanceTask(id, 3, "T$id", false, active, TaskStatus.OK, null, null, null, null, null, null)

    private val tires = Measurements(tires = TireMeasurement(treadFront = Measured(BigDecimal("35"))))
    private val log = MaintenanceLog(9, LocalDate.of(2026, 11, 9), 24100, setOf(1L, 4L), "Reifen", tires)

    private fun viewModel(savedState: SavedStateHandle = SavedStateHandle()): LogMaintenanceViewModel {
        vehicles.vehicleResult = Outcome.Success(vehicle)
        maintenance.tasksResult = Outcome.Success(listOf(task(1), task(2), task(4, active = false)))
        if (maintenance.singleLogResult == null) maintenance.singleLogResult = Outcome.Success(log)
        return LogMaintenanceViewModel(
            3, vehicles, maintenance, savedState, measurements,
            today = { today }, shimDebounceMillis = 0, decimalSeparator = ',', logId = 9,
        )
    }

    @Test fun theFormShowsTheEntry() {
        val state = viewModel().state.value
        assertTrue(state.editingLog)
        assertEquals(LocalDate.of(2026, 11, 9), state.date)
        assertEquals("24100", state.mileageInput)
        assertEquals("Reifen", state.notes)
        assertEquals(setOf(1L, 4L), state.selected)
        // A switched-off task of the entry stays in the form, or saving would drop it from the entry.
        assertEquals(listOf(1L, 2L, 4L), state.tasks.map { it.id }.sorted())
        assertEquals("35", state.measurements.tires!!.treadFront)
    }

    @Test fun aCorrectedMeasurementIsSaved() {
        val vm = viewModel()
        vm.onTires(vm.state.value.measurements.tires!!.copy(treadFront = "3,5"))
        vm.save()
        val call = maintenance.updateLogCalls.single()
        assertEquals(9L, call.logId)
        assertEquals(24100, call.call.mileage)
        assertEquals(setOf(1L, 4L), call.call.taskIds)
        assertEquals(BigDecimal("3.5"), call.call.measurements!!.tires!!.treadFront.value)
        assertTrue(maintenance.logCalls.isEmpty())
        assertEquals(LogResult.CHANGED, vm.state.value.done)
    }

    @Test fun withoutAConnectionTheEntryCannotBeOpened() {
        maintenance.singleLogResult = Outcome.Failure(AppError.Network)
        val state = viewModel().state.value
        assertEquals(AppError.Network, state.loadError)
        assertNull(state.vehicle)
    }

    @Test fun withoutAConnectionSavingKeepsTheInput() {
        maintenance.updateLogResult = Outcome.Failure(AppError.Network)
        val vm = viewModel()
        vm.onNotes("Reifen neu")
        vm.save()
        assertEquals(LogError.Save(AppError.Network), vm.state.value.error)
        assertEquals("Reifen neu", vm.state.value.notes)
        assertFalse(vm.state.value.locked)
    }

    @Test fun anEntryDeletedMeanwhileSaysSo() {
        maintenance.singleLogResult = Outcome.Failure(AppError.NotFound)
        assertTrue(viewModel().state.value.logGone)
    }

    @Test fun anEntryDeletedBeforeSavingSaysSo() {
        maintenance.updateLogResult = Outcome.Failure(AppError.NotFound)
        val vm = viewModel()
        vm.save()
        assertTrue(vm.state.value.logGone)
    }

    @Test fun deletingTheEntry() {
        val vm = viewModel()
        vm.delete()
        assertEquals(listOf(3L to 9L), maintenance.deleteLogCalls)
        assertEquals(LogResult.DELETED, vm.state.value.done)
    }

    @Test fun anEntryThatIsAlreadyGoneCountsAsDeleted() {
        maintenance.deleteLogResult = Outcome.Failure(AppError.NotFound)
        val vm = viewModel()
        vm.delete()
        assertEquals(LogResult.DELETED, vm.state.value.done)
    }

    @Test fun aFailedDeleteKeepsTheForm() {
        maintenance.deleteLogResult = Outcome.Failure(AppError.Network)
        val vm = viewModel()
        vm.delete()
        assertEquals(LogError.Save(AppError.Network), vm.state.value.error)
        assertNull(vm.state.value.done)
        assertFalse(vm.state.value.locked)
    }

    @Test fun aNewMaintenanceCannotBeDeleted() {
        vehicles.vehicleResult = Outcome.Success(vehicle)
        maintenance.tasksResult = Outcome.Success(listOf(task(1)))
        val vm = LogMaintenanceViewModel(3, vehicles, maintenance, SavedStateHandle(), measurements, today = { today })
        vm.delete()
        assertTrue(maintenance.deleteLogCalls.isEmpty())
    }

    @Test fun aRestoredFormKeepsTheUsersInput() {
        val saved = SavedStateHandle()
        val first = viewModel(saved)
        first.onNotes("geändert")
        val restored = viewModel(saved).state.value
        assertEquals("geändert", restored.notes)
        assertTrue(restored.editingLog)
    }
}
