package de.bikemaintainer.app.ui.logmaintenance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import de.bikemaintainer.app.domain.AppError
import de.bikemaintainer.app.domain.MaintenanceLog
import de.bikemaintainer.app.domain.MaintenanceTask
import de.bikemaintainer.app.domain.Outcome
import de.bikemaintainer.app.domain.TaskStatus
import de.bikemaintainer.app.domain.Vehicle
import de.bikemaintainer.app.domain.VehicleType
import de.bikemaintainer.app.ui.FakeMaintenanceRepository
import de.bikemaintainer.app.ui.FakeMeasurementRepository
import de.bikemaintainer.app.ui.FakeVehicleRepository
import de.bikemaintainer.app.ui.MainDispatcherRule
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-h1200dp")
class LogMaintenanceScreenTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val mainRule = MainDispatcherRule()

    private val vehicles = FakeVehicleRepository()
    private val maintenance = FakeMaintenanceRepository()
    private val today = LocalDate.of(2026, 11, 9)
    private val vehicle = Vehicle(3, "Africa Twin", VehicleType.MOTORCYCLE, null, null, 2020, LocalDate.of(2020, 5, 1), 24500)
    private val done = mutableListOf<LogResult>()

    private fun task(id: Long, name: String, status: TaskStatus) =
        MaintenanceTask(id, 3, name, false, true, status, null, if (status == TaskStatus.OVERDUE) -100 else null, null, null, null, null)

    private var cameras = 0

    private fun show() {
        vehicles.vehicleResult = Outcome.Success(vehicle)
        vehicles.updateMileageResult = Outcome.Success(vehicle)
        maintenance.tasksResult = Outcome.Success(
            listOf(task(1, "Ölwechsel", TaskStatus.OVERDUE), task(2, "Kette", TaskStatus.DUE_SOON)),
        )
        val vm = LogMaintenanceViewModel(3, vehicles, maintenance, SavedStateHandle(), FakeMeasurementRepository(), today = { today })
        compose.setContent { LogMaintenanceScreen(vm, onBack = {}, onDone = { done += it }, onScanOdometer = { cameras++ }) }
    }

    @Test fun theMileageCanBePhotographed() {
        show()
        compose.onNodeWithContentDescription("Tacho fotografieren").performClick()
        assertEquals(1, cameras)
    }

    @Test fun logMaintenanceEndToEnd() {
        show()
        compose.onNode(hasText("Ölwechsel")).assertIsOn()
        compose.onNode(hasText("Kette")).assertIsOn()
        compose.onNode(hasText("Kette")).performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText("Notiz (optional)")).performScrollTo().performTextInput("Neues Öl")
        compose.onNodeWithText("Material und Kosten im Webportal ergänzen.").performScrollTo().assertExists()
        compose.onNodeWithText("Speichern").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, maintenance.logCalls.size)
        assertEquals(setOf(1L), maintenance.logCalls.single().taskIds)
        assertEquals("Neues Öl", maintenance.logCalls.single().notes)
        assertEquals(listOf(LogResult.SAVED), done)
    }

    @Test fun noTaskShowsError() {
        show()
        compose.onNode(hasText("Ölwechsel")).performClick()
        compose.onNode(hasText("Kette")).performClick()
        compose.onNodeWithText("Speichern").performScrollTo().performClick()
        compose.onNodeWithText("Bitte mindestens eine Aufgabe auswählen.").assertExists()
        assertEquals(0, maintenance.logCalls.size)
    }

    @Test fun noRaiseChoiceForAHigherMileage() {
        show()
        compose.onNode(hasSetTextAction() and hasText("Kilometerstand (km)")).performTextClearance()
        compose.onNode(hasSetTextAction() and hasText("Kilometerstand (km)")).performTextInput("24800")
        // The server raises the vehicle's mileage with the log (backend#90): nothing to choose.
        compose.onNodeWithText("anheben", substring = true).assertDoesNotExist()
    }

    @Test fun taskRowIsOneToggleableNode() {
        show()
        val node = compose.onNode(hasText("Ölwechsel") and hasText("Überfällig um 100 km"))
        node.assertIsOn()
        val state = node.fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
        assertEquals(ToggleableState.On, state)
        assertEquals(Role.Checkbox, node.fetchSemanticsNode().config[SemanticsProperties.Role])
    }

    @Test fun onDoneIsCalledOnceEvenWhenTheScreenIsRecreated() {
        vehicles.vehicleResult = Outcome.Success(vehicle)
        maintenance.tasksResult = Outcome.Success(listOf(task(1, "Ölwechsel", TaskStatus.OVERDUE)))
        val vm = LogMaintenanceViewModel(3, vehicles, maintenance, SavedStateHandle(), FakeMeasurementRepository(), today = { today })
        var generation by mutableIntStateOf(0)
        compose.setContent {
            // A new key drops the old composition and builds a fresh one around the same ViewModel (like a rotation).
            key(generation) { LogMaintenanceScreen(vm, onBack = {}, onDone = { done += it }) }
        }
        compose.onNodeWithText("Speichern").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf(LogResult.SAVED), done)
        generation++
        compose.waitForIdle()
        assertEquals(listOf(LogResult.SAVED), done)
    }

    @Test fun formIsLockedAfterSaving() {
        show()
        compose.onNodeWithText("Speichern").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNode(hasText("Ölwechsel")).assertIsNotEnabled()
        compose.onNodeWithText("Notiz (optional)").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Tacho fotografieren").assertIsNotEnabled()
    }

    @Test fun vehicleDeletedOnSaveShowsNotFoundWithBack() {
        show()
        maintenance.logResult = Outcome.Failure(AppError.NotFound)
        compose.onNodeWithText("Speichern").performScrollTo().performClick()
        compose.onNodeWithText("Das Fahrzeug wurde nicht gefunden.").assertExists()
        compose.onNodeWithText("Zurück").assertExists()
        compose.onNodeWithText("Speichern").assertDoesNotExist()
    }

    @Test fun datePickerSurvivesStateRestoration() {
        vehicles.vehicleResult = Outcome.Success(vehicle)
        maintenance.tasksResult = Outcome.Success(listOf(task(1, "Ölwechsel", TaskStatus.OVERDUE)))
        val vm = LogMaintenanceViewModel(3, vehicles, maintenance, SavedStateHandle(), FakeMeasurementRepository(), today = { today })
        val restoration = StateRestorationTester(compose)
        restoration.setContent { LogMaintenanceScreen(vm, onBack = {}, onDone = {}) }
        compose.onNode(hasText("Datum", substring = true) and hasClickAction()).performClick()
        compose.onNodeWithText("Abbrechen").assertExists()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Abbrechen").assertExists()
    }

    @Test fun editingAQueuedEntryNamesItsDeletedTask() {
        val id = "5b2c3f8e-1d4a-4c1e-9f00-00000000a001"
        val outbox = de.bikemaintainer.app.data.storage.InMemoryOutbox()
        kotlinx.coroutines.runBlocking {
            outbox.add(
                de.bikemaintainer.app.data.storage.OutboxEntry(
                    id = id,
                    vehicleId = 3,
                    createdAt = 0,
                    log = de.bikemaintainer.app.data.repository.logRequest(
                        java.util.UUID.fromString(id), today, 24100, setOf(1L, 9L), null, null,
                    ),
                    problem = "REJECTED",
                    taskNames = mapOf(9L to "Zündkerzen"),
                ),
            )
        }
        vehicles.vehicleResult = Outcome.Success(vehicle)
        maintenance.tasksResult = Outcome.Success(listOf(task(1, "Ölwechsel", TaskStatus.OVERDUE), task(2, "Kette", TaskStatus.DUE_SOON)))
        val vm = LogMaintenanceViewModel(
            3, vehicles, maintenance, SavedStateHandle(), FakeMeasurementRepository(), today = { today },
            pendingId = id, pending = de.bikemaintainer.app.data.repository.PendingRepository(outbox),
        )
        compose.setContent { LogMaintenanceScreen(vm, onBack = {}, onDone = { done += it }) }
        compose.onNodeWithText("Eintrag bearbeiten").assertExists()
        compose.onNodeWithText("„Zündkerzen“ gibt es nicht mehr.").assertExists()
        compose.onNode(hasText("Ölwechsel")).assertIsOn()
        compose.onNode(hasText("Kette")).assertIsOff()
        compose.onNodeWithText("Speichern").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf(LogResult.UPDATED), done)
        assertEquals(0, maintenance.logCalls.size)
    }

    private fun showLog(log: Outcome<MaintenanceLog>) {
        vehicles.vehicleResult = Outcome.Success(vehicle)
        maintenance.tasksResult = Outcome.Success(listOf(task(1, "Ölwechsel", TaskStatus.OK)))
        maintenance.singleLogResult = log
        val vm = LogMaintenanceViewModel(
            3, vehicles, maintenance, SavedStateHandle(), FakeMeasurementRepository(), today = { today }, logId = 9,
        )
        compose.setContent { LogMaintenanceScreen(vm, onBack = {}, onDone = { done += it }) }
    }

    private val entry = MaintenanceLog(9, LocalDate.of(2026, 11, 1), 24100, setOf(1L), null, null)

    @Test fun anEntryOfTheLogBookCanBeDeletedAfterAsking() {
        showLog(Outcome.Success(entry))
        compose.onNodeWithText("Wartung bearbeiten").assertExists()
        compose.onNodeWithText("Wartung löschen").performScrollTo().performClick()
        compose.onNodeWithText("Wartung löschen?").assertExists()
        compose.onNodeWithText("Abbrechen").performClick()
        assertEquals(emptyList<Pair<Long, Long>>(), maintenance.deleteLogCalls)

        compose.onNodeWithText("Wartung löschen").performScrollTo().performClick()
        compose.onNodeWithText("Löschen").performClick()
        compose.waitForIdle()
        assertEquals(listOf(3L to 9L), maintenance.deleteLogCalls)
        assertEquals(listOf(LogResult.DELETED), done)
    }

    @Test fun aNewMaintenanceHasNoDeleteButton() {
        show()
        compose.onNodeWithText("Wartung löschen").assertDoesNotExist()
    }

    @Test fun anEntryDeletedInTheWebAppSaysSo() {
        showLog(Outcome.Failure(AppError.NotFound))
        compose.onNodeWithText("Der Eintrag wurde in der Web-App gelöscht.").assertExists()
    }

    @Test fun withoutAConnectionAnEntryCannotBeChanged() {
        showLog(Outcome.Failure(AppError.Network))
        compose.onNodeWithText("Bearbeiten geht nur mit Verbindung.").assertExists()
    }

    @Test fun savingWithoutAConnectionSaysEditingNeedsOne() {
        maintenance.updateLogResult = Outcome.Failure(AppError.Network)
        showLog(Outcome.Success(entry))
        compose.onNodeWithText("Speichern").performScrollTo().performClick()
        compose.onNodeWithText("Bearbeiten geht nur mit Verbindung.").performScrollTo().assertExists()
    }
}
