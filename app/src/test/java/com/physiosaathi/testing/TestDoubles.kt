package com.physiosaathi.testing

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import com.physiosaathi.account.GoogleAccounts
import com.physiosaathi.account.GoogleIdentity
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.data.db.AccountDao
import com.physiosaathi.data.db.AccountEntity
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.sync.ApiResult
import com.physiosaathi.sync.BackupServer
import com.physiosaathi.sync.SyncErrorKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.json.JSONObject
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/*
 * Stand-ins shared by the ViewModel and screen tests.
 *
 * The rule throughout: fake only what cannot run on a PC (the Google sheet, the network), and
 * use the real thing for the rest -- the real repositories, the real Room database (in memory),
 * the real password hashing. A test that passes against a fake of the code it is meant to
 * check proves nothing about a patient's phone.
 */

/**
 * Runs `viewModelScope` on a test dispatcher, so a test decides when time passes.
 *
 * Standard rather than Unconfined: work that comes back from the database's own threads is
 * queued here and run on the test thread, in order, instead of running on whatever thread
 * happened to finish it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = StandardTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

/** The app's real database, in memory, so each test starts from nothing. */
fun inMemoryDatabase(context: Context): PhysioDatabase =
    Room.inMemoryDatabaseBuilder(context, PhysioDatabase::class.java)
        .allowMainThreadQueries()
        .build()

/** DataStore without a file, which is all SettingsRepository needs from it. */
class MemoryPreferences : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> get() = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        val next = transform(state.value)
        state.value = next
        return next
    }
}

/** The one-row account table, in memory. */
class MemoryAccountDao(initial: AccountEntity? = null) : AccountDao {
    val row = MutableStateFlow(initial)
    override suspend fun put(account: AccountEntity) { row.value = account }
    override suspend fun get(): AccountEntity? = row.value
    override fun observe(): Flow<AccountEntity?> = row
    override suspend fun count(): Int = if (row.value == null) 0 else 1
    override suspend fun clear() { row.value = null }
}

/** An account row as the app writes it, with hashes that are not checked by these tests. */
fun accountRow(email: String = "mansi@example.com", googleSubject: String? = null) = AccountEntity(
    email = email,
    displayName = "Mansi",
    passwordHash = "not-checked",
    passwordSalt = "not-checked",
    passwordIterations = 1,
    securityQuestion = "first_school",
    securityAnswerHash = "not-checked",
    securityAnswerSalt = "not-checked",
    createdAtMillis = 1_700_000_000_000,
    googleSubject = googleSubject,
)

/**
 * The Google account sheet, which only a phone with Google Play services can show.
 *
 * [results] are handed out one per opening; [opened] counts the openings, so a test can check
 * that a sheet was or was not shown.
 */
class FakeGoogleAccounts(
    context: Context,
    private val configured: Boolean = true,
    results: List<GoogleSignInResult> = emptyList(),
) : GoogleAccounts(context) {
    private val queue = ArrayDeque(results)
    var opened = 0
        private set

    override fun isConfigured(): Boolean = configured

    override suspend fun signIn(activityContext: Context): GoogleSignInResult {
        opened++
        return queue.removeFirstOrNull() ?: GoogleSignInResult.Cancelled
    }
}

fun googleIdentity(subject: String = "g-mansi", email: String = "mansi@example.com") =
    GoogleIdentity(idToken = "id-token-$subject", subject = subject, email = email, displayName = "Mansi")

/**
 * The backup server, answering from a script.
 *
 * Every call is written to [calls] in a short form, passwords included, so a test can check
 * exactly what would have left the phone. Answers not scripted default to "it worked".
 */
class FakeBackupServer : BackupServer {
    val calls = mutableListOf<String>()
    val googleAnswers = ArrayDeque<ApiResult<String>>()
    var passwordAnswer: ApiResult<String> = ApiResult.Ok("server-token")
    var registerAnswer: ApiResult<String> = ApiResult.Ok("server-token")
    var serverUpdatedAt: Long? = null
    var uploadedAt = 5_000L
    val uploads = mutableListOf<JSONObject>()

    override suspend fun register(email: String, password: String): ApiResult<String> {
        calls += "register:$email:$password"
        return registerAnswer
    }

    override suspend fun signIn(email: String, password: String): ApiResult<String> {
        calls += "signin:$email:$password"
        return passwordAnswer
    }

    override suspend fun signInWithGoogle(
        idToken: String,
        accountPassword: String?,
        replaceExisting: Boolean,
    ): ApiResult<String> {
        calls += "google:$idToken:$accountPassword:$replaceExisting"
        return googleAnswers.removeFirstOrNull() ?: ApiResult.Ok("server-token")
    }

    override suspend fun backupUpdatedAt(token: String): ApiResult<Long?> {
        calls += "meta"
        return ApiResult.Ok(serverUpdatedAt)
    }

    override suspend fun upload(token: String, snapshot: JSONObject): ApiResult<Long> {
        calls += "upload"
        uploads += snapshot
        return ApiResult.Ok(uploadedAt)
    }

    override suspend fun download(token: String): ApiResult<JSONObject> {
        calls += "download"
        return ApiResult.Failed(SyncErrorKind.NO_BACKUP_THERE)
    }

    override suspend fun deleteBackup(token: String): ApiResult<Unit> {
        calls += "deleteBackup"
        return ApiResult.Ok(Unit)
    }

    override suspend fun deleteAccount(token: String): ApiResult<Unit> {
        calls += "deleteAccount"
        return ApiResult.Ok(Unit)
    }

    /** Only the calls that carry a credential: what a patient's password or token was sent to. */
    val signIns: List<String> get() = calls.filter { it.startsWith("signin") || it.startsWith("google") || it.startsWith("register") }
}
