package de.bikemaintainer.app.ui.customspec

import de.bikemaintainer.app.domain.AppError
import de.bikemaintainer.app.domain.CustomLimits
import de.bikemaintainer.app.domain.CustomSpecification
import de.bikemaintainer.app.domain.CustomSpecificationDraft
import de.bikemaintainer.app.domain.CustomSpecificationInput
import de.bikemaintainer.app.domain.CustomSpecificationRemoved
import de.bikemaintainer.app.domain.CustomSpecificationSaved
import de.bikemaintainer.app.domain.MaintenanceTask
import de.bikemaintainer.app.domain.Outcome
import de.bikemaintainer.app.domain.TaskStatus
import de.bikemaintainer.app.ui.FakeCustomSpecificationRepository
import de.bikemaintainer.app.ui.FakeMaintenanceRepository
import de.bikemaintainer.app.ui.MainDispatcherRule
import java.math.BigDecimal
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CustomSpecificationsViewModelTest {
    @get:Rule val mainRule = MainDispatcherRule(UnconfinedTestDispatcher())

    private val repo = FakeCustomSpecificationRepository()
    private val maintenance = FakeMaintenanceRepository()
    private val idle = CustomSpecification(7, "Leerlauf", "U/min", BigDecimal("1100"), BigDecimal("1300"), taskId = 1)
    private val old = CustomSpecification(8, "Alt", "mm", max = BigDecimal.ONE, archived = true)

    private fun viewModel(): CustomSpecificationsViewModel {
        repo.listResult = Outcome.Success(listOf(idle, old))
        maintenance.tasksResult = Outcome.Success(
            listOf(
                MaintenanceTask(1, 3, "Zündkerzen", false, true, TaskStatus.OK, null, null, null, null, null, null),
                MaintenanceTask(2, 3, "Aus", false, false, TaskStatus.OK, null, null, null, null, null, null),
            ),
        )
        return CustomSpecificationsViewModel(3, repo, maintenance, decimalSeparator = ',')
    }

    @Test
    fun loadsTargetValuesAndActiveTasks() {
        val s = viewModel().state.value
        assertEquals(listOf(idle), s.active)
        assertEquals(listOf(old), s.archived)
        assertEquals(listOf(1L), s.tasks.map { it.id })
    }

    @Test
    fun failedLoadCanBeRetried() {
        repo.listResult = Outcome.Failure(AppError.Network)
        val vm = CustomSpecificationsViewModel(3, repo, maintenance)
        assertEquals(AppError.Network, vm.state.value.loadError)
        repo.listResult = Outcome.Success(listOf(idle))
        vm.retryLoad()
        assertEquals(listOf(idle), vm.state.value.specifications)
    }

    @Test
    fun createsAValidNewOneAndReportsIt() {
        val vm = viewModel()
        vm.startNew()
        vm.edit { CustomSpecificationDraft("Elektrodenabstand", "mm", "0,6", "0,7", 1) }
        vm.save()
        assertEquals(CustomSpecificationInput("Elektrodenabstand", "mm", BigDecimal("0.6"), BigDecimal("0.7"), 1), repo.inputs.single())
        assertNull(vm.state.value.editor)
        assertEquals(CustomNotice(CustomNotice.Kind.CREATED, "Elektrodenabstand"), vm.state.value.notice)
    }

    @Test
    fun invalidOrTakenNameIsNotSent() {
        val vm = viewModel()
        vm.startNew()
        vm.edit { CustomSpecificationDraft("leerlauf", "U/min", "900") }
        vm.save()
        assertTrue(vm.state.value.editor!!.showErrors)
        assertEquals(emptyList<Any>(), repo.inputs)
    }

    @Test
    fun editingKeepsItsOwnNameAndUpdates() {
        val vm = viewModel()
        vm.startEdit(7)
        assertEquals(CustomSpecificationDraft("Leerlauf", "U/min", "1100", "1300", 1), vm.state.value.editor!!.draft)
        vm.edit { it.copy(max = "1250") }
        vm.save()
        assertEquals("update 3 7", repo.calls.last { it.startsWith("update") })
        assertEquals(CustomNotice.Kind.UPDATED, vm.state.value.notice!!.kind)
    }

    @Test
    fun conflictsAreToldApart() {
        val vm = viewModel()
        vm.startNew()
        vm.edit { CustomSpecificationDraft("Neu", "mm", "1") }
        repo.saveResult = Outcome.Failure(AppError.Http(409, CustomLimits.LIMIT_CODE))
        vm.save()
        assertEquals(CustomSaveError.Limit, vm.state.value.editor!!.error)
        repo.saveResult = Outcome.Failure(AppError.Http(409, "CONFLICT"))
        vm.save()
        assertEquals(CustomSaveError.NameTaken, vm.state.value.editor!!.error)
        repo.saveResult = Outcome.Failure(AppError.Network)
        vm.save()
        assertEquals(CustomSaveError.Other(AppError.Network), vm.state.value.editor!!.error)
        vm.cancelEdit()
        assertNull(vm.state.value.editor)
    }

    @Test
    fun deleteAsksFirstAndTellsWhenArchived() {
        val vm = viewModel()
        vm.askDelete(7)
        assertEquals(idle, vm.state.value.confirmDelete)
        vm.dismissDelete()
        assertNull(vm.state.value.confirmDelete)
        repo.deleteResult = Outcome.Success(CustomSpecificationRemoved.ARCHIVED)
        vm.askDelete(7)
        vm.confirmDelete()
        assertEquals("delete 3 7", repo.calls.last { it.startsWith("delete") })
        assertEquals(CustomNotice(CustomNotice.Kind.ARCHIVED, "Leerlauf"), vm.state.value.notice)
    }

    @Test
    fun failedDeleteIsReported() {
        val vm = viewModel()
        repo.deleteResult = Outcome.Failure(AppError.NotFound)
        vm.askDelete(7)
        vm.confirmDelete()
        assertEquals(CustomSaveError.Other(AppError.NotFound), vm.state.value.actionError)
    }

    @Test
    fun restoresAnArchivedOne() {
        val vm = viewModel()
        vm.restore(8)
        assertEquals("restore 3 8", repo.calls.last { it.startsWith("restore") })
        assertEquals(CustomNotice(CustomNotice.Kind.RESTORED, "Alt"), vm.state.value.notice)
        repo.restoreResult = Outcome.Failure(AppError.Http(409, CustomLimits.LIMIT_CODE))
        vm.restore(8)
        assertEquals(CustomSaveError.Limit, vm.state.value.actionError)
    }

    @Test
    fun restoredNameOnCreateIsReported() {
        val vm = viewModel()
        repo.saveResult = Outcome.Success(CustomSpecificationSaved.RESTORED)
        vm.startNew()
        vm.edit { CustomSpecificationDraft("Alt", "mm", max = "1") }
        vm.save()
        assertEquals(CustomNotice.Kind.RESTORED, vm.state.value.notice!!.kind)
    }
}
