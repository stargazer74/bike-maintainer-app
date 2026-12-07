package de.bikemaintainer.app.ui.taskform

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import de.bikemaintainer.app.domain.AppError
import de.bikemaintainer.app.domain.TaskDraft
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de")
class TaskFormScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun show(state: TaskFormUiState) {
        compose.setContent { TaskFormContent(state, onBack = {}, onRetry = {}, onEdit = {}, onSave = {}) }
    }

    @Test fun deletedTaskSaysTheTaskIsGone() {
        show(TaskFormUiState(editing = true, loadError = AppError.NotFound))
        compose.onNodeWithText("Die Aufgabe wurde nicht gefunden.").assertExists()
        compose.onNodeWithText("Das Fahrzeug wurde nicht gefunden.").assertDoesNotExist()
    }

    @Test fun taskDeletedWhileEditingSaysSoOnSave() {
        show(TaskFormUiState(editing = true, draft = TaskDraft(name = "Kette", intervalKm = "1000"), saveError = AppError.NotFound))
        compose.onNodeWithText("Die Aufgabe wurde nicht gefunden.").assertExists()
    }

    @Test fun missingIntervalIsExplained() {
        show(TaskFormUiState(editing = false, draft = TaskDraft(name = "Kette"), showErrors = true))
        compose.onNodeWithText("Bitte ein Intervall in km und/oder Monaten eingeben.").assertExists()
    }

    @Test fun theQuestionOffersSavingAnywayOrGoingBack() {
        var confirmed = 0
        var dismissed = 0
        val draft = TaskDraft(name = "Ölwechsel", intervalKm = "5000", firstDueKm = "50000")
        compose.setContent {
            TaskFormContent(
                TaskFormUiState(editing = false, draft = draft, currentMileage = 52000, askOverdue = true),
                onBack = {}, onRetry = {}, onEdit = {}, onSave = {},
                onConfirmOverdue = { confirmed++ }, onDismissOverdue = { dismissed++ },
            )
        }
        compose.onNodeWithText("Sofort überfällig?").assertExists()
        compose.onNodeWithText(QUESTION).assertExists()
        compose.onNodeWithText("Trotzdem speichern").performClick()
        compose.onNodeWithText("Zurück").performClick()
        assertEquals(1, confirmed)
        assertEquals(1, dismissed)
    }

    @Test fun withoutTheQuestionNoDialogIsShown() {
        val draft = TaskDraft(name = "Ölwechsel", intervalKm = "5000", firstDueKm = "50000")
        show(TaskFormUiState(editing = false, draft = draft, currentMileage = 52000))
        compose.onNodeWithText(QUESTION).assertDoesNotExist()
        compose.onNodeWithText(HINT).performScrollTo().assertExists()
        compose.onNodeWithText(INTERVAL_HINT).assertExists()
    }

    @Test fun aTaskWithAMaintenanceEntryShowsTheLastServiceInsteadOfFirstDue() {
        val draft = TaskDraft(name = "Ölwechsel", intervalKm = "5000", firstDueKm = "500")
        show(
            TaskFormUiState(
                editing = true, draft = draft, currentMileage = 52000,
                lastServiceDate = LocalDate.of(2026, 5, 1), lastServiceMileage = 48000,
            ),
        )
        compose.onNodeWithText("Erstmals fällig bei km (optional)").assertDoesNotExist()
        compose.onNodeWithText(HINT).assertDoesNotExist()
        compose.onNodeWithText("Zuletzt erledigt am 01.05.2026 bei 48.000 km. $LAST_HINT").performScrollTo().assertExists()
    }

    @Test fun onlyWhatIsKnownOfTheLastServiceIsNamed() {
        val draft = TaskDraft(name = "Ölwechsel", intervalKm = "5000")
        var state by mutableStateOf(TaskFormUiState(editing = true, draft = draft, lastServiceMileage = 48000))
        compose.setContent { TaskFormContent(state, onBack = {}, onRetry = {}, onEdit = {}, onSave = {}) }
        compose.onNodeWithText("Zuletzt erledigt bei 48.000 km. $LAST_HINT").performScrollTo().assertExists()
        state = TaskFormUiState(editing = true, draft = draft, lastServiceDate = LocalDate.of(2026, 5, 1))
        compose.onNodeWithText("Zuletzt erledigt am 01.05.2026. $LAST_HINT").performScrollTo().assertExists()
    }

    private companion object {
        const val QUESTION = "Diese Aufgabe wäre sofort überfällig. Wurde sie schon erledigt? Dann trag sie über „Wartung erfassen“ ein."
        const val HINT = "Nur für Aufgaben, die noch nie erledigt wurden: wann sie zum ersten Mal fällig sind – nicht die letzte Wartung. Die Monate zählen ab der Erstzulassung. Eine schon erledigte Wartung trägst du über „Wartung erfassen“ ein."
        const val INTERVAL_HINT = "Fällig nach Kilometern und/oder Monaten – was zuerst erreicht ist. Gezählt wird ab der letzten Wartung im Wartungsbuch."
        const val LAST_HINT = "Das Intervall zählt ab dieser Wartung. Eine falsch erfasste Wartung korrigierst du im Wartungsbuch."
    }
}
