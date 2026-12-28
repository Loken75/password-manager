package com.passwordmanager.android.ui.sync

import androidx.annotation.StringRes
import com.passwordmanager.android.R
import com.passwordmanager.android.sync.SyncAction
import com.passwordmanager.sync.EntryField
import com.passwordmanager.sync.SyncCause
import com.passwordmanager.sync.SyncState

/** Titre court de l'état. CONFLICTS se compte à part (`sync_conflict_count`). */
@StringRes
fun stateLabel(state: SyncState): Int = when (state) {
    SyncState.DISABLED -> R.string.sync_state_disabled
    SyncState.UP_TO_DATE -> R.string.sync_state_up_to_date
    SyncState.PENDING -> R.string.sync_state_pending
    SyncState.RUNNING -> R.string.sync_state_running
    SyncState.OFFLINE -> R.string.sync_state_offline
    SyncState.CONFLICTS -> R.string.sync_state_conflicts
    SyncState.ERROR -> R.string.sync_state_error
    SyncState.KEY_MISMATCH -> R.string.sync_state_key_mismatch
    SyncState.REMOTE_SUSPECT -> R.string.sync_state_remote_suspect
}

/** Explication en clair, ou `null` s'il n'y a rien à ajouter au titre. */
@StringRes
fun causeText(state: SyncState, cause: SyncCause): Int? = when (state) {
    SyncState.DISABLED -> R.string.sync_cause_disabled
    SyncState.KEY_MISMATCH -> R.string.sync_cause_key_mismatch
    else -> when (cause) {
        SyncCause.NONE, SyncCause.CANCELLED -> null
        SyncCause.NETWORK -> R.string.sync_cause_network
        SyncCause.AUTHENTICATION -> R.string.sync_cause_authentication
        SyncCause.KEY_MISSING -> R.string.sync_cause_key_missing
        SyncCause.HOST_KEY -> R.string.sync_cause_host_key
        SyncCause.REMOTE_ACCESS_DENIED -> R.string.sync_cause_access_denied
        SyncCause.REMOTE_PATH_MISSING -> R.string.sync_cause_path_missing
        SyncCause.REMOTE_REFUSED -> R.string.sync_cause_refused
        SyncCause.LOCKED_BY_OTHER, SyncCause.CONTENTION -> R.string.sync_cause_busy
        SyncCause.REMOTE_VAULT_MISSING -> R.string.sync_cause_vault_missing
        SyncCause.REMOTE_VAULT_EMPTY, SyncCause.REMOTE_VAULT_UNREADABLE -> R.string.sync_cause_vault_damaged
        SyncCause.REMOTE_VAULT_TOO_LARGE -> R.string.sync_cause_vault_too_large
        SyncCause.LOCAL_STORAGE -> R.string.sync_cause_local_storage
        SyncCause.INTERNAL -> R.string.sync_cause_internal
    }
}

@StringRes
fun actionLabel(action: SyncAction): Int = when (action) {
    SyncAction.CHECK_HOST_KEY -> R.string.sync_action_host_key
    SyncAction.RESOLVE_CONFLICTS -> R.string.sync_action_conflicts
    SyncAction.CONFIRM_PASSWORD -> R.string.sync_action_password
    SyncAction.RECREATE_REMOTE -> R.string.sync_action_recreate
}

@StringRes
fun fieldLabel(field: EntryField): Int = when (field) {
    EntryField.TITLE -> R.string.entry_title
    EntryField.USERNAME -> R.string.entry_username
    EntryField.EMAIL -> R.string.entry_email
    EntryField.PASSWORD -> R.string.entry_password
    EntryField.PIN -> R.string.entry_pin
    EntryField.PRIVATE_KEY -> R.string.settings_sftp_key
    EntryField.URL -> R.string.entry_url
    EntryField.CATEGORY -> R.string.entry_category
    EntryField.TAGS -> R.string.entry_tags
    EntryField.KEY_TYPE -> R.string.sync_field_key_type
    EntryField.FINGERPRINT -> R.string.sync_field_fingerprint
    EntryField.PUBLIC_KEY -> R.string.ssh_key_public_key
    EntryField.NOTES -> R.string.entry_notes
    EntryField.FAVORITE -> R.string.entry_favorite
}
