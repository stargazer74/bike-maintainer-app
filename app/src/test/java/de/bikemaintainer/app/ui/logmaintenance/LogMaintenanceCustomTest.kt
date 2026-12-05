package de.bikemaintainer.app.ui.logmaintenance

import androidx.lifecycle.SavedStateHandle
import de.bikemaintainer.app.domain.CustomMeasurement
import de.bikemaintainer.app.domain.CustomSpecification
import de.bikemaintainer.app.domain.LatestMeasurements
import de.bikemaintainer.app.domain.MaintenanceTask
import de.bikemaintainer.app.domain.MeasurementContext
import de.bikemaintainer.app.domain.MeasurementStatus
import de.bikemaintainer.app.domain.Measurements
import de.bikemaintainer.app.domain.Outcome
import de.bikemaintainer.app.domain.Specification
import de.bikemaintainer.app.domain.TaskStatus
import de.bikemaintainer.app.domain.Vehicle
import de.bikemaintainer.app.domain.VehicleType
import de.bikemaintainer.app.ui.FakeMaintenanceRepository
import de.bikemaintainer.app.ui.FakeMeasurementRepository
import de.bikemaintainer.app.ui.FakeVehicleRepository
import de.bikemaintainer.app.ui.MainDispatcherRule
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** Own target values in the log form (app#117). */
@OptIn(ExperimentalCoroutinesApi::class)
class LogMaintenanceCustomTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @get:Rule val mainRule = MainDispatcherRule(dispatcher)

    private val vehicles = FakeVehicleRepository()
    private val maintenance = FakeMaintenanceRepository()
    private val measurements = FakeMeasurementRepository()
    private val vehicle = Vehicle(3, "Africa Twin", VehicleType.MOTORCYCLE, null, null, 2020, LocalDate.of(2020, 5, 1), 24500)

    private val gap = CustomSpecification(10, "Elektrodenabstand", "mm", BigDecimal("0.6"), BigDecimal("0.7"), taskId = 1)
    private val idle = CustomSpecification(11, "Leerlauf", "U/min", BigDecimal("1100"), null)
    private val old = CustomSpecification(12, "Alt", "mm", max = BigDecimal.ONE, archived = true)

    private fun viewModel(savedState: SavedStateHandle = SavedStateHandle()): LogMaintenanceViewModel {
        vehicles.vehicleResult = Outcome.Success(vehicle)
        maintenance.tasksResult = Outcome.Success(
            listOf(MaintenanceTask(1, 3, "Zündkerzen", false, true, TaskStatus.OVERDUE, null, null, null, null, null, null)),
        )
        measurements.contextResult = Outcome.Success(
            MeasurementContext(emptyList(), Specification(), LatestMeasurements(), listOf(gap, idle, old)),
        )
        return LogMaintenanceViewModel(
            3, vehicles, maintenance, savedState, measurements,
            today = { LocalDate.of(2026, 11, 9) }, shimDebounceMillis = 0, decimalSeparator = ',',
        )
    }

    private fun rows(vm: LogMaintenanceViewModel): List<CustomRow> = vm.state.value.let {
        customRows(it.measurementContext!!.customSpecifications, it.measurements, it.selected)
    }

    @Test
    fun targetValueOfATickedTaskIsSuggestedOthersCanBeAdded() {
        val vm = viewModel()
        assertEquals(listOf(CustomRow(10, gap, "", suggested = true)), rows(vm))
        assertEquals(listOf(idle), addableCustom(vm.state.value.measurementContext!!.customSpecifications, rows(vm)))
        vm.toggleTask(1)
        assertEquals(emptyList<CustomRow>(), rows(vm))
    }

    @Test
    fun typedValueIsSentEmptySuggestionsAreNot() {
        val vm = viewModel()
        vm.onCustom(10, "-0,8")
        vm.save()
        assertEquals(listOf(CustomMeasurement(10, BigDecimal("-0.8"))), maintenance.logCalls.single().measurements?.custom)
    }

    @Test
    fun nothingTypedSendsNoMeasurements() {
        val vm = viewModel()
        vm.save()
        assertNull(maintenance.logCalls.single().measurements)
    }

    @Test
    fun addingAndRemovingByHandOnlyForActiveOnes() {
        val vm = viewModel()
        vm.addCustom(11)
        vm.addCustom(12)
        assertEquals(listOf(10L, 11L), rows(vm).map { it.specificationId })
        assertEquals(false, rows(vm).last().suggested)
        vm.removeCustom(11)
        assertEquals(listOf(10L), rows(vm).map { it.specificationId })
    }

    @Test
    fun invalidValueBlocksTheSave() {
        val vm = viewModel()
        vm.onCustom(10, "0,1234")
        vm.save()
        assertEquals(LogError.Measurements, vm.state.value.error)
        assertEquals(emptyList<Any>(), maintenance.logCalls)
    }

    @Test
    fun valuesSurviveProcessDeath() {
        val saved = SavedStateHandle()
        viewModel(saved).onCustom(11, "1200")
        assertEquals("1200", viewModel(saved).state.value.measurements.customValue(11))
    }

    @Test
    fun draftsOfUnknownTargetValuesComeLastAndStoredValuesReadLikeInput() {
        val drafts = Measurements(custom = listOf(CustomMeasurement(99, BigDecimal("1.50")), CustomMeasurement(10, BigDecimal("0.65"))))
            .toDrafts(',')
        assertEquals(listOf(CustomDraft(99, "1,5"), CustomDraft(10, "0,65")), drafts.custom)
        val rows = customRows(listOf(gap), drafts, emptySet())
        assertEquals(listOf(CustomRow(10, gap, "0,65", false), CustomRow(99, null, "1,5", false)), rows)
        assertEquals(MeasurementStatus.OK, rangeStatus("0,65", MeasureKind.CUSTOM, gap.min, gap.max))
        assertEquals(MeasurementStatus.OUT_OF_RANGE, rangeStatus("-1", MeasureKind.CUSTOM, gap.min, gap.max))
    }
}
