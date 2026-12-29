package com.passwordmanager.android.ui.audit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.security.AuditReport
import com.passwordmanager.security.HibpChecker
import com.passwordmanager.vault.PasswordEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

data class SecurityAuditUiState(
    // À risque
    val weakEntries: List<PasswordEntry> = emptyList(),
    val duplicateEntries: List<PasswordEntry> = emptyList(),
    val oldEntries: List<PasswordEntry> = emptyList(),
    val breachedEntries: List<PasswordEntry> = emptyList(),
    /** Dernières vérifications qui ont trouvé des fuites, pour écarter celles corrigées depuis. */
    val scans: List<HibpChecker.Scan> = emptyList(),
    val passwordExpiryDays: Int = 180,
    // Points forts
    val strongEntries: List<PasswordEntry> = emptyList(),
    val uniquePercent: Int = 100,
    // Vue d'ensemble
    val total: Int = 0,
    val score20: Int = 0,
    val score: Int = 0,
    val totalIssues: Int = 0,
    /** Entrées à reprendre, comptées une fois même si elles cumulent plusieurs défauts. */
    val toReview: Int = 0,
    // Composition
    val categoriesCount: Int = 0,
    val favoritesCount: Int = 0,
    // Complétude
    val noUrlCount: Int = 0,
    val noEmailCount: Int = 0,
    // Activité
    val addedLast30: Int = 0,
    val modifiedLast30: Int = 0,
    val oldestAgeDays: Long? = null,
    // HIBP
    val isCheckingBreaches: Boolean = false,
    val breachError: Boolean = false,
    val breachesChecked: Boolean = false
)

@HiltViewModel
class SecurityAuditViewModel @Inject constructor(
    private val sessionHolder: SessionHolder
) : ViewModel() {

    private val _uiState = MutableStateFlow(SecurityAuditUiState())
    val uiState: StateFlow<SecurityAuditUiState> = _uiState.asStateFlow()

    init {
        runAudit()
        viewModelScope.launch { sessionHolder.vaultChanges.drop(1).collect { runAudit() } }
    }

    fun runAudit() {
        val service = sessionHolder.vaultService ?: return
        val vault = sessionHolder.vault ?: return

        val report = AuditReport(vault, service, LocalDate.now())
        _uiState.update { state ->
            state.copy(
                weakEntries = report.weak,
                strongEntries = report.strong,
                duplicateEntries = report.reused,
                oldEntries = report.old,
                passwordExpiryDays = report.expiryDays,
                total = report.all.size,
                score = report.score,
                score20 = Math.round(report.score / 5f),
                uniquePercent = report.uniquePercent,
                categoriesCount = report.categories,
                favoritesCount = report.favorites,
                noUrlCount = report.withoutUrl,
                noEmailCount = report.withoutEmail,
                addedLast30 = report.recentlyAdded,
                modifiedLast30 = report.recentlyModified,
                oldestAgeDays = report.oldestDays.takeIf { it >= 0 }
            // Une entrée supprimée ou changée depuis la vérification n'est plus à corriger.
            ).withBreached(state.scans.flatMap { it.stillBreached(report.all) }.distinctBy { it.id })
        }
    }

    fun checkBreaches() {
        val service = sessionHolder.vaultService ?: return
        _uiState.update { it.copy(isCheckingBreaches = true, breachError = false) }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val scan = HibpChecker.checkAll(service.search("")) { ensureActive() }
                _uiState.update { it.withScan(scan) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(isCheckingBreaches = false, breachError = true) }
            }
        }
    }
}

private fun SecurityAuditUiState.withBreached(breached: List<PasswordEntry>): SecurityAuditUiState {
    val lists = listOf(weakEntries, duplicateEntries, oldEntries, breached)
    return copy(
        breachedEntries = breached,
        totalIssues = lists.sumOf { it.size },
        toReview = lists.flatMap { list -> list.map { it.id } }.toSet().size
    )
}

/** Sans réponse pour tous, par exemple hors ligne : ce n'est pas « aucune fuite », et les fuites déjà connues restent. */
internal fun SecurityAuditUiState.withScan(scan: HibpChecker.Scan): SecurityAuditUiState {
    val breached = if (scan.isIncomplete) (breachedEntries + scan.breached).distinctBy { it.id } else scan.breached
    return withBreached(breached).copy(
        scans = if (scan.isIncomplete) scans + scan else listOf(scan),
        isCheckingBreaches = false,
        breachError = scan.isIncomplete,
        breachesChecked = breachesChecked || !scan.isIncomplete || breached.isNotEmpty()
    )
}
