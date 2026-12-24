package com.physiosaathi.ui.caregiver

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import com.physiosaathi.ui.components.QuietButton
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.account.AccountRole
import com.physiosaathi.account.Credentials
import com.physiosaathi.domain.CaregiverSummary
import com.physiosaathi.domain.CustomExercise
import com.physiosaathi.engine.Exercises
import com.physiosaathi.sync.InviteCode
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.LinkedPatient
import com.physiosaathi.sync.ShareId
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.ui.account.GoogleProblem
import com.physiosaathi.ui.account.PasswordField
import com.physiosaathi.ui.components.BottomActions
import com.physiosaathi.ui.components.CircleIconButton
import com.physiosaathi.ui.components.IconBadge
import com.physiosaathi.ui.components.InitialBadge
import com.physiosaathi.ui.components.MenuRow
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioField
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.ProgressBar
import com.physiosaathi.ui.components.ScreenColumn
import com.physiosaathi.ui.components.SectionHeading
import com.physiosaathi.ui.components.SegmentedPills
import com.physiosaathi.ui.components.TabBar
import com.physiosaathi.ui.components.TabItem
import com.physiosaathi.ui.components.formatDate
import com.physiosaathi.ui.components.formatTimeOfDay
import com.physiosaathi.ui.components.stepTransition
import com.physiosaathi.ui.components.withHoldTime
import com.physiosaathi.ui.history.ProgressSection
import com.physiosaathi.ui.home.DialTile
import com.physiosaathi.ui.session.DemoThumbnail
import com.physiosaathi.ui.session.sideLabel
import com.physiosaathi.ui.settings.backupErrorText
import com.physiosaathi.ui.theme.PanelTone
import com.physiosaathi.ui.theme.StatusColors
import java.text.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import kotlin.math.abs

/**
 * Following somebody else's progress, as a family member or as their doctor.
 *
 * A doctor logs in on the login page and this is their whole app ([onSignedOut] is then
 * given). A family member signs in here, and gets here from the login page or from Settings,
 * because their phone may also be a patient's. The figures are labelled with how old they are:
 * they are as of the patient's last backup, never live. A family member only looks; a doctor
 * also writes the plan, on a page of its own (PlanEditor.kt).
 *
 * Drawn with the patient's own components, not a second design: the Home today-tiles,
 * the Progress charts, the Plan exercise cards with their moving thumbnails, the same
 * cards, headings and 56dp buttons. A family member who also uses the app as a patient
 * should not have to learn it twice, and a doctor glancing between the patient's phone
 * and their own should see the same figures drawn the same way.
 */
@Composable
fun CaregiverScreen(
    /** Null when there is nothing behind this screen, as for a doctor. */
    onBack: (() -> Unit)?,
    entryRole: LinkRole = LinkRole.CAREGIVER,
    /** Where to go once nobody is signed in here. Without it, this screen asks them itself. */
    onSignedOut: (() -> Unit)? = null,
    viewModel: CaregiverViewModel = viewModel(
        key = "caregiver-${entryRole.name}",
        factory = CaregiverViewModel.factory(entryRole),
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Adding somebody is on a page of its own, away from the figures of the ones they have.
    var adding by rememberSaveable { mutableStateOf(false) }
    val addingNow = adding && state.phase == CaregiverPhase.DASHBOARD
    val closeAdding = {
        adding = false
        // A family member's code stays in its box, but what was wrong with it is not said on the
        // page behind this one.
        if (entryRole != LinkRole.DOCTOR) viewModel.setLinkCode(state.linkCode)
    }
    BackHandler(enabled = addingNow, onBack = closeAdding)
    // A doctor picks a patient from a list, and everything about that patient is on a page of its
    // own with their name in the bar, so no figure can be read as somebody else's.
    var openEmail by rememberSaveable { mutableStateOf<String?>(null) }
    val open = state.patients
        .firstOrNull { it.email == openEmail }
        .takeIf { entryRole == LinkRole.DOCTOR && state.phase == CaregiverPhase.DASHBOARD && !addingNow }
    val closePatient = { openEmail = null; viewModel.closePatient() }
    BackHandler(enabled = open != null, onBack = closePatient)
    // Not in the click: the list can be tapped while something is loading, and a page that
    // Android had thrown away comes back with only the email.
    LaunchedEffect(open?.email, state.selectedEmail, state.busy) {
        if (open != null && !state.busy && state.selectedEmail != open.email) viewModel.selectPatient(open.email)
    }
    // Nothing here leads away while the account is being deleted: leaving would not stop it, and
    // they would not find out whether it was done.
    val deleting = state.deletion?.running == true
    BackHandler(enabled = deleting) {}
    // A family member has two places, the figures and their own profile, in a bar along the bottom.
    val family = entryRole != LinkRole.DOCTOR && state.phase == CaregiverPhase.DASHBOARD && !deleting
    var profileChosen by rememberSaveable { mutableStateOf(false) }
    val onProfile = family && profileChosen
    LaunchedEffect(state.phase) {
        if (state.phase == CaregiverPhase.SIGN_IN) { profileChosen = false; adding = false }
    }
    BackHandler(enabled = onProfile && !addingNow) { profileChosen = false }
    // Somebody new has just been linked: show them. Once, and not again when the phone is turned.
    val linkedEmail = state.noticeEmail.takeIf { family && state.notice == R.string.caregiver_linked_ok }
    var shownEmail by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(linkedEmail) {
        if (linkedEmail != null && linkedEmail != shownEmail) { profileChosen = false; adding = false }
        shownEmail = linkedEmail
    }
    val figuresScroll = rememberScrollState()
    val profileScroll = rememberScrollState()
    // Whose plan is being written. Kept as an email, so that coming back to a page Android had
    // thrown away cannot open it on whoever happens to be first in the list.
    var writingFor by rememberSaveable { mutableStateOf<String?>(null) }
    val writing = state.patients
        .firstOrNull { it.email == writingFor && it.role == LinkRole.DOCTOR }
        .takeIf { state.phase == CaregiverPhase.DASHBOARD }

    // Also when coming back from writing a plan.
    LifecycleStartEffect(viewModel, writing == null) {
        if (writing == null) viewModel.backOnScreen()
        onStopOrDispose {}
    }

    if (onSignedOut != null) {
        LaunchedEffect(state.phase) { if (state.phase == CaregiverPhase.SIGN_IN) onSignedOut() }
    }

    val here = when {
        writing != null -> Page(PageKind.EDITOR, writing)
        open != null -> Page(PageKind.PATIENT, open)
        addingNow -> Page(PageKind.ADD)
        else -> Page(PageKind.FIRST)
    }
    AnimatedContent(
        here,
        transitionSpec = stepTransition { from, to -> to.kind > from.kind },
        // Fresh facts about the same patient are not a new page.
        contentKey = { it.kind to it.patient?.email },
        label = "page",
    ) { page ->
        when (page.kind) {
            PageKind.EDITOR -> page.patient?.let { patient ->
                PlanEditorScreen(
                    patient = patient,
                    onClose = { writingFor = null },
                    onSent = { viewModel.planSent(it, patient); writingFor = null },
                )
            }
            PageKind.PATIENT -> page.patient?.let { patient ->
                PatientPage(patient, state, closePatient, viewModel::refresh, onWritePlan = { writingFor = patient.email })
            }
            PageKind.ADD -> CaregiverPage(
                stringResource(if (family) R.string.caregiver_link_another else R.string.doctor_add_patient),
                state,
                onBack = closeAdding,
                onRefresh = viewModel::refresh.takeIf { state.requests.isNotEmpty() },
            ) {
                if (family) {
                    LinkWithCode(state, viewModel)
                    // Under the button that brings it about, where they are looking.
                    CaregiverMessages(state.copy(notice = null))
                } else {
                    AddPatientPage(state, viewModel)
                }
            }
            PageKind.FIRST -> CaregiverPage(
                when {
                    onProfile -> stringResource(R.string.caregiver_profile)
                    // With more than one to follow, whose figures these are, where it does not
                    // scroll away. With only one there is nobody to mix them up with.
                    family -> state.followedName?.takeIf { state.patients.size > 1 }
                        ?: stringResource(R.string.family_title)
                    entryRole != LinkRole.DOCTOR -> stringResource(R.string.caregiver_title)
                    state.phase == CaregiverPhase.SIGN_IN -> stringResource(R.string.doctor_title)
                    else -> stringResource(R.string.doctor_patients_title)
                },
                state,
                // The profile is a tab: the bar leads away from it, as from the patient's own tabs.
                onBack = onBack.takeUnless { deleting || onProfile },
                onRefresh = viewModel::refresh.takeIf {
                    state.phase == CaregiverPhase.DASHBOARD && !deleting && !onProfile
                },
                bottomBar = {
                    if (family) {
                        TabBar(FAMILY_TABS, if (onProfile) 1 else 0, onSelect = { profileChosen = it == 1 })
                    }
                },
                scroll = if (onProfile) profileScroll else figuresScroll,
            ) {
                when (state.phase) {
                    CaregiverPhase.LOADING -> LoadingState()
                    CaregiverPhase.SIGN_IN -> if (onSignedOut == null) SignInForm(state, viewModel) else LoadingState()
                    CaregiverPhase.DASHBOARD ->
                        if (deleting) {
                            LoadingState(stringResource(R.string.caregiver_deleting_account))
                        } else if (entryRole == LinkRole.DOCTOR) {
                            PatientList(state, viewModel, onAddPatient = { adding = true }, onOpen = { openEmail = it })
                        } else if (onProfile) {
                            FamilyProfile(state, viewModel, onChosen = { profileChosen = false }, onLink = { adding = true })
                        } else {
                            Dashboard(state, viewModel)
                        }
                }
            }
        }
    }
}

/** A family member's two places. */
private val FAMILY_TABS = listOf(
    TabItem(R.drawable.ic_set_family, R.string.family_title),
    TabItem(R.drawable.ic_profile, R.string.caregiver_profile),
)

/** What is on screen, in the order one page opens from another. */
private enum class PageKind { FIRST, ADD, PATIENT, EDITOR }

private data class Page(val kind: PageKind, val patient: LinkedPatient? = null)

/**
 * The frame of every page here: a title, the way back, and Refresh in the corner.
 *
 * The bar that shows something is loading has its place under the title all the time, so that
 * the page does not jump down and up again with every refresh.
 */
@Composable
private fun CaregiverPage(
    title: String,
    state: CaregiverUiState,
    onBack: (() -> Unit)?,
    onRefresh: (() -> Unit)?,
    bottomBar: @Composable () -> Unit = {},
    scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        topBar = {
            Column {
                PhysioTopBar(
                    title,
                    onBack = onBack,
                    actions = {
                        if (onRefresh != null) {
                            CircleIconButton(R.drawable.ic_refresh, stringResource(R.string.caregiver_refresh), onRefresh)
                        }
                    },
                )
                Box(Modifier.fillMaxWidth().height(4.dp).padding(horizontal = 16.dp)) {
                    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        },
        bottomBar = bottomBar,
    ) { padding -> ScreenColumn(padding, scroll = scroll, content = content) }
}

/** Checking for a saved sign-in. A spinner with words, never a blank screen. */
@Composable
internal fun LoadingState(text: String = stringResource(R.string.caregiver_loading)) {
    Column(
        Modifier.fillMaxWidth().padding(top = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CircularProgressIndicator()
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/** A section heading, as everywhere else. */
@Composable
internal fun SectionTitle(text: String) = SectionHeading(text)

/** A small pill label, as the level badge on Home: filled container, bold label. */
@Composable
internal fun Pill(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

// ----- sign-in ---------------------------------------------------------------------------

@Composable
private fun SignInForm(state: CaregiverUiState, viewModel: CaregiverViewModel) {
    val context = LocalContext.current

    Text(
        stringResource(
            if (viewModel.entryRole == LinkRole.DOCTOR) R.string.doctor_intro
            else R.string.caregiver_intro,
        ),
        style = MaterialTheme.typography.bodyLarge,
    )

    PhysioField(
        value = state.email,
        onValueChange = viewModel::setEmail,
        label = { Text(stringResource(R.string.auth_email)) },
        isError = state.emailMalformed,
        supportingText = if (state.emailMalformed) {
            { Text(stringResource(R.string.err_email_malformed)) }
        } else {
            null
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Next,
            autoCorrectEnabled = false,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
    PasswordField(
        value = state.password,
        onChange = viewModel::setPassword,
        label = R.string.auth_password,
        isError = state.passwordTooShort,
        supportingText = if (state.passwordTooShort) {
            stringResource(R.string.err_password_short, Credentials.MIN_PASSWORD)
        } else {
            stringResource(R.string.caregiver_password_detail, Credentials.MIN_PASSWORD)
        },
    )
    InviteCodeField(
        value = state.inviteCode,
        onChange = viewModel::setInviteCode,
        detail = stringResource(R.string.caregiver_code_detail),
        formatError = state.codeFormatError,
    )

    Button(
        onClick = viewModel::signInWithPassword,
        enabled = state.signInReady,
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
        Text(
            stringResource(
                if (state.createAccount) R.string.caregiver_create_action else R.string.auth_sign_in,
            ),
            style = MaterialTheme.typography.titleMedium,
        )
    }
    TextButton(
        onClick = { viewModel.setCreateAccount(!state.createAccount) },
        enabled = !state.busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text(
            stringResource(
                if (state.createAccount) R.string.caregiver_have_account
                else R.string.caregiver_new_here,
            ),
            style = MaterialTheme.typography.bodyLarge,
        )
    }

    if (viewModel.googleOffered) {
        HorizontalDivider()
        QuietButton(
            onClick = { viewModel.signInWithGoogle(context) },
            enabled = state.googleReady,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text(stringResource(R.string.auth_google), style = MaterialTheme.typography.titleMedium) }
    }

    CaregiverMessages(state)
}

// ----- dashboard -------------------------------------------------------------------------

/** Everybody the doctor looks after. A tap opens that patient's page; no figures are shown here. */
@Composable
private fun PatientList(
    state: CaregiverUiState,
    viewModel: CaregiverViewModel,
    onAddPatient: () -> Unit,
    onOpen: (patientEmail: String) -> Unit,
) {
    CaregiverMessages(state)

    if (state.patients.isEmpty() && !state.checked) {
        LoadingState()
    } else if (state.patients.isEmpty()) {
        // After a failed look the message above says so. "No patients" would be a guess.
        if (state.error == null) EmptyCard(
            icon = R.drawable.ic_set_family,
            text = if (state.requestsWaiting > 0) {
                stringResource(R.string.doctor_requests_waiting, state.requestsWaiting)
            } else {
                stringResource(R.string.doctor_no_patients)
            },
        )
        Button(
            onClick = onAddPatient,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Text(stringResource(R.string.doctor_add_patient), style = MaterialTheme.typography.titleMedium)
        }
    } else {
        Panel(tone = PanelTone.DEEP, padding = 0.dp) {
            MenuRow(
                icon = R.drawable.ic_nav_plus,
                label = stringResource(R.string.doctor_add_patient),
                subtitle = if (state.requestsWaiting > 0) {
                    stringResource(R.string.doctor_requests_waiting, state.requestsWaiting)
                } else {
                    state.shareId?.let { stringResource(R.string.doctor_your_id, it) }
                },
                onClick = onAddPatient,
            )
        }
        Panel(padding = 0.dp, spacing = 0.dp) {
            state.patients.forEach { patient -> PatientListRow(patient, onClick = { onOpen(patient.email) }) }
        }
    }

    SignOutSection(state, viewModel)
}

@Composable
private fun PatientListRow(patient: LinkedPatient, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        InitialBadge(patient.name ?: patient.email, size = 48.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(patient.name ?: patient.email, style = MaterialTheme.typography.titleMedium)
            // Two patients may share a name, but never an ID.
            listOfNotNull(patient.shareId, backupLine(patient)).forEach {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
        )
    }
}

/** One patient, as the doctor sees them, with the way to write their plan always in reach. */
@Composable
private fun PatientPage(
    open: LinkedPatient,
    state: CaregiverUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onWritePlan: () -> Unit,
) {
    // Never anybody else's figures, not even while these are on their way. Their own stay up
    // while they are fetched again, and while the page slides away.
    var last by remember(open.email) { mutableStateOf<DashboardPatient?>(null) }
    state.patient?.takeIf { it.patient.email == open.email }?.let { last = it }
    val patient = last
    val loading = state.busy || state.selectedEmail != open.email
    CaregiverPage(
        open.name ?: open.email,
        state,
        onBack,
        onRefresh,
        bottomBar = {
            if (open.role == LinkRole.DOCTOR && patient != null) {
                BottomActions {
                    Button(onClick = onWritePlan, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Text(
                            stringResource(if (state.plan == null) R.string.doctor_plan_write else R.string.doctor_plan_change),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
        },
    ) {
        // First, because "the plan was sent" would go unseen under all the charts.
        CaregiverMessages(state)
        if (patient != null) {
            PatientDashboard(patient) { PlanStatusCard(plan = state.plan, loaded = state.planLoaded) }
        } else if (loading) {
            LoadingState()
        }
    }
}

/** What a family member sees first: how the one they follow is doing. */
@Composable
private fun Dashboard(state: CaregiverUiState, viewModel: CaregiverViewModel) {
    // First, because under the figures it would go unseen.
    CaregiverMessages(state)
    val patient = state.patient
    if (state.patients.isEmpty() && state.checked) {
        if (state.error == null) EmptyCard(icon = R.drawable.ic_set_family, text = stringResource(R.string.caregiver_no_patients))
        // Nobody yet, so the way to begin is here and not only on the profile.
        LinkWithCode(state, viewModel)
    } else if (patient != null) {
        PatientDashboard(patient)
    } else if (state.busy || !state.checked) {
        LoadingState()
    }
}

/**
 * A family member's own page, laid out as Settings is: whom they follow, then the account they do
 * it with. What stands here is not said again beside the figures.
 */
@Composable
private fun FamilyProfile(
    state: CaregiverUiState,
    viewModel: CaregiverViewModel,
    onChosen: () -> Unit,
    onLink: () -> Unit,
) {
    // With nobody to follow yet, the first page is where to begin, and it has the box for the code.
    if (state.patients.isNotEmpty()) {
        val note = stringResource(R.string.caregiver_read_only) + " " + stringResource(R.string.caregiver_not_live)
        SectionTitle(stringResource(R.string.caregiver_patients_title))
        Panel(padding = 0.dp, spacing = 0.dp) {
            if (state.patients.size == 1) {
                PersonRow(state.nameOf(state.patients.first()), detail = note)
            } else {
                state.patients.forEach { patient ->
                    val selected = patient.email == state.selectedEmail
                    PersonRow(
                        state.nameOf(patient),
                        Modifier.selectable(selected = selected, enabled = !state.busy, role = Role.RadioButton) {
                            viewModel.selectPatient(patient.email)
                            onChosen()
                        },
                        ticked = selected,
                    )
                }
                Text(
                    note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
            MenuRow(R.drawable.ic_nav_plus, stringResource(R.string.caregiver_link_another), onLink)
        }
    }

    SectionTitle(stringResource(R.string.auth_account))
    var leaving by rememberSaveable { mutableStateOf(false) }
    Panel(padding = 0.dp, spacing = 0.dp) {
        PersonRow(state.email)
        MenuRow(R.drawable.ic_set_logout, stringResource(R.string.auth_sign_out), { leaving = true }, opens = false)
    }
    if (leaving) {
        LogOutDialog(
            enabled = !state.busy,
            onLogOut = { leaving = false; viewModel.signOut() },
            onStay = { leaving = false },
        )
    }
    DeleteAccountCard(state, viewModel)
}

/** Somebody, with their initial. The one whose figures are shown has a tick. As wide apart as a [MenuRow]. */
@Composable
private fun PersonRow(name: String, modifier: Modifier = Modifier, detail: String? = null, ticked: Boolean = false) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        InitialBadge(name, size = 44.dp)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (ticked) Icon(painterResource(R.drawable.ic_check), contentDescription = null)
    }
}

/** Following one more person, with the code they sent. */
@Composable
private fun LinkWithCode(state: CaregiverUiState, viewModel: CaregiverViewModel) {
    InviteCodeField(
        value = state.linkCode,
        onChange = viewModel::setLinkCode,
        detail = stringResource(R.string.caregiver_code_another_detail),
        formatError = state.codeFormatError,
    )
    Button(
        onClick = viewModel::linkWithCode,
        enabled = !state.busy && state.linkCode.isNotBlank(),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        Text(stringResource(R.string.caregiver_link_action), style = MaterialTheme.typography.titleMedium)
    }
}

/** A row is easily touched by accident, and coming back takes the password. So it asks, and says what goes. */
@Composable
private fun LogOutDialog(enabled: Boolean, onLogOut: () -> Unit, onStay: () -> Unit) {
    AlertDialog(
        onDismissRequest = onStay,
        title = { Text(stringResource(R.string.caregiver_sign_out_title)) },
        text = {
            Text(stringResource(R.string.caregiver_sign_out_detail), Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = {
            TextButton(onClick = onLogOut, enabled = enabled) { Text(stringResource(R.string.auth_sign_out)) }
        },
        dismissButton = { TextButton(onClick = onStay) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun SignOutSection(state: CaregiverUiState, viewModel: CaregiverViewModel) {
    QuietButton(
        onClick = viewModel::signOut,
        enabled = !state.busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        Text(stringResource(R.string.auth_sign_out), style = MaterialTheme.typography.titleMedium)
    }
    Text(
        stringResource(R.string.caregiver_sign_out_detail),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    DeleteAccountCard(state, viewModel)
}

/** Apart from logging out, and in red words: one can be undone and the other cannot. */
@Composable
private fun DeleteAccountCard(state: CaregiverUiState, viewModel: CaregiverViewModel) {
    Panel(Modifier.padding(top = 8.dp), padding = 0.dp) {
        MenuRow(
            icon = R.drawable.ic_set_clear,
            label = stringResource(R.string.backup_delete_account),
            onClick = viewModel::askToDeleteAccount,
            tone = PanelTone.SAND,
            danger = true,
        )
    }
    state.deletion?.let { DeleteAccountDialog(it, viewModel) }
}

/**
 * Whether to delete the account, with what is lost and what is not. What went wrong is said in
 * here too: the row that opened it is at the foot of the page, and the messages are at the top.
 */
@Composable
private fun DeleteAccountDialog(deletion: AccountDeletion, viewModel: CaregiverViewModel) {
    val context = LocalContext.current
    var password by remember { mutableStateOf("") }
    val problem = deletion.problem?.let { stringResource(backupErrorText(it, google = false)) }
    AlertDialog(
        onDismissRequest = viewModel::keepAccount,
        title = { Text(stringResource(R.string.backup_confirm_account_title)) },
        text = {
            // Scrolls: with large text and the keyboard open there is little room left.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (deletion.role) {
                    null -> problem?.let { Text(it) }
                    else -> {
                        problem?.let { Text(it, color = StatusColors.warning) }
                        Text(
                            stringResource(
                                if (deletion.role == AccountRole.DOCTOR) R.string.doctor_delete_account_body
                                else R.string.caregiver_delete_account_body,
                            ),
                        )
                        if (deletion.hasPassword) {
                            PasswordField(password, { password = it }, R.string.auth_password, ImeAction.Done)
                        } else {
                            Text(stringResource(R.string.backup_delete_google_prompt))
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (deletion.role == null) {
                TextButton(onClick = viewModel::keepAccount) { Text(stringResource(R.string.action_ok)) }
            } else {
                val ready = !deletion.hasPassword || password.isNotEmpty()
                TextButton(
                    enabled = ready,
                    onClick = {
                        if (deletion.hasPassword) viewModel.deleteAccount(password)
                        else viewModel.deleteGoogleAccount(context)
                    },
                ) {
                    Text(
                        stringResource(R.string.action_delete),
                        color = if (ready) MaterialTheme.colorScheme.error else Color.Unspecified,
                    )
                }
            }
        },
        dismissButton = {
            if (deletion.role != null) {
                TextButton(onClick = viewModel::keepAccount) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

/** When this patient's records were last saved, in a few words. */
@Composable
private fun backupLine(patient: LinkedPatient): String {
    // LocalConfiguration, not Locale.getDefault(): the latter is not observed by
    // composition, so dates would keep the old language (lint: NonObservableLocale).
    val locale = LocalConfiguration.current.locales[0]
    return patient.backupUpdatedAtMillis?.let { updatedAt ->
        stringResource(
            R.string.caregiver_backup_on,
            DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(updatedAt)),
        )
    } ?: stringResource(R.string.caregiver_no_backup_short)
}

/** Nothing to show yet, and why. */
@Composable
internal fun EmptyCard(icon: Int, text: String) {
    Panel(spacing = 12.dp) {
        IconBadge(icon)
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/** What there is to know about a patient, a page at a time instead of one very long one. */
private enum class PatientTab(val label: Int) {
    OVERVIEW(R.string.doctor_tab_overview),
    PROGRESS(R.string.nav_progress),
    PLAN(R.string.doctor_tab_plan),
}

/** One patient's progress. [planStatus] is what became of the plan, for the doctor who wrote it. */
@Composable
private fun PatientDashboard(
    patient: DashboardPatient,
    planStatus: (@Composable () -> Unit)? = null,
) {
    val locale = LocalConfiguration.current.locales[0]
    val summary = patient.summary
    val forDoctor = patient.patient.role == LinkRole.DOCTOR

    // How old the figures are, before any figure, so that nothing below can be mistaken for live.
    // For a doctor the name is in the bar, which does not scroll away.
    if (!forDoctor) {
        patient.backupUpdatedAtMillis?.let { updatedAt ->
            Text(
                stringResource(
                    R.string.caregiver_up_to,
                    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(Date(updatedAt)),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            InitialBadge(patient.name ?: patient.patient.email, size = 52.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                patient.patient.shareId?.let { ShareIdText(it, MaterialTheme.typography.titleMedium) }
                patient.backupUpdatedAtMillis?.let { updatedAt ->
                    Text(
                        stringResource(
                            R.string.caregiver_as_of_backup,
                            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(Date(updatedAt)),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    patient.fetchedAtMillis?.let { fetchedAt ->
        FamilyWarning(
            stringResource(
                R.string.caregiver_offline_cached,
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
                    .format(Date(fetchedAt)),
            ),
        )
    }
    patient.backupUpdatedAtMillis?.let { updatedAt ->
        if (CaregiverSummary.isStale(updatedAt, System.currentTimeMillis())) {
            FamilyWarning(stringResource(R.string.caregiver_stale))
        }
    }

    if (patient.noBackupYet || summary == null) {
        planStatus?.invoke()
        EmptyCard(
            icon = R.drawable.ic_set_backup,
            text = stringResource(R.string.caregiver_no_backup_yet),
        )
        return
    }

    var tab by rememberSaveable(patient.patient.email) { mutableStateOf(PatientTab.OVERVIEW) }
    // A family member has today's exercises and medicines by name on the first page, with everything
    // the plan says about them. A page with the same names again would tell them nothing more.
    val tabs = if (forDoctor) PatientTab.entries else listOf(PatientTab.OVERVIEW, PatientTab.PROGRESS)
    SegmentedPills(tabs, tab, label = { stringResource(it.label) }, onSelect = { tab = it })
    AnimatedContent(
        tab,
        transitionSpec = stepTransition { from, to -> to > from },
        label = "patient tab",
    ) { shown ->
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (shown) {
                PatientTab.OVERVIEW -> {
                    if (!forDoctor) TodayByName(patient, summary)
                    TodayTiles(patient, summary, forDoctor)
                    WeekCard(summary, forDoctor)
                    PainCard(summary)
                }
                // The patient's own charts, drawn by the patient's own code from the backup.
                PatientTab.PROGRESS -> {
                    patient.trends?.let { trends -> ProgressSection(trends) }
                    if (forDoctor) RomCard(summary)
                }
                PatientTab.PLAN -> {
                    planStatus?.invoke()
                    PlanCard(patient)
                    MedicinesCard(patient)
                }
            }
        }
    }
}

/**
 * Which of today's exercises were done and which medicines were taken, one by one, for somebody
 * at home who may want to ask about the one that was not.
 */
@Composable
private fun TodayByName(patient: DashboardPatient, summary: CaregiverSummary) {
    // Before today's first backup nothing is known of today, and "not yet" would be a guess.
    val known = patient.backupUpdatedAtMillis?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() == LocalDate.now()
    } == true
    val waiting = stringResource(if (known) R.string.caregiver_not_yet else R.string.caregiver_not_known)

    TodayCard(R.string.caregiver_today_exercises, summary.exercisesTodayDone, summary.exercisesTodayPlanned) {
        patient.exercisesToday.forEach { progress ->
            val item = progress.item
            val definition = Exercises.byId(item.exerciseId)
            val side = if (definition?.oneSided == true) stringResource(sideLabel(item.side)) + " · " else ""
            TodayRow(
                name = exerciseName(item.exerciseId),
                detail = side + withHoldTime(
                    pluralStringResource(R.plurals.plan_item_summary, item.sets, item.sets, item.repsPerSet, item.timesPerDay),
                    item.exerciseId,
                    item.holdSeconds,
                ),
                status = when {
                    progress.finished -> stringResource(R.string.cd_done)
                    progress.done > 0 -> stringResource(R.string.caregiver_done_of, progress.done, item.timesPerDay)
                    else -> waiting
                },
                done = progress.finished,
            ) {
                if (definition != null) DemoThumbnail(definition, Modifier.size(48.dp))
                else IconBadge(R.drawable.ic_nav_exercises)
            }
        }
    }
    TodayCard(R.string.caregiver_today_medicines, summary.medicinesTodayTaken, summary.medicinesTodayPlanned) {
        patient.dosesToday.forEach { slot ->
            TodayRow(
                name = slot.medicine.name,
                detail = listOf(slot.medicine.dose, formatTimeOfDay(slot.timeOfDay)).filter { it.isNotBlank() }.joinToString(" · "),
                status = if (slot.taken) stringResource(R.string.caregiver_taken) else waiting,
                done = slot.taken,
            ) { IconBadge(R.drawable.ic_medicine) }
        }
    }
}

@Composable
private fun TodayCard(@StringRes title: Int, done: Int, planned: Int, rows: @Composable ColumnScope.() -> Unit) {
    Panel(spacing = 14.dp) {
        SummaryRow(
            stringResource(title),
            if (planned == 0) stringResource(R.string.caregiver_nothing_planned)
            else stringResource(R.string.caregiver_done_of, done, planned),
        )
        rows()
    }
}

/** One exercise or dose: what it is, and in words whether it was done. */
@Composable
private fun TodayRow(name: String, detail: String, status: String, done: Boolean, picture: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        picture()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                status,
                style = MaterialTheme.typography.labelLarge,
                color = if (done) StatusColors.good else MaterialTheme.colorScheme.onSurface,
            )
        }
        if (done) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = StatusColors.good)
    }
}

/**
 * Today at a glance, in Home's tiles: the same dials the patient sees, so "3 of 4"
 * means the same thing on both phones. A family member has the first two by name instead.
 */
@Composable
private fun TodayTiles(patient: DashboardPatient, summary: CaregiverSummary, forDoctor: Boolean) {
    val visit = patient.nextVisitEpochDay?.let {
        stringResource(R.string.home_overview_visit, formatDate(LocalDate.ofEpochDay(it)))
    }
    if (forDoctor || visit != null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (forDoctor) {
                Text(
                    stringResource(R.string.home_overview_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
            }
            visit?.let {
                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    val tiles = buildList<@Composable (Modifier) -> Unit> {
        if (forDoctor) add { m ->
            DialTile(
                title = stringResource(R.string.caregiver_today_exercises),
                icon = R.drawable.ic_activity_exercise,
                fraction = fractionOf(summary.exercisesTodayDone, summary.exercisesTodayPlanned),
                value = summary.exercisesTodayDone.toString(),
                unit = stringResource(R.string.home_meds_of, summary.exercisesTodayPlanned),
                caption = if (summary.exercisesTodayPlanned == 0) stringResource(R.string.caregiver_nothing_planned) else null,
                spoken = stringResource(R.string.caregiver_today_exercises) + ": " +
                    stringResource(
                        R.string.caregiver_done_of,
                        summary.exercisesTodayDone,
                        summary.exercisesTodayPlanned,
                    ),
                tone = PanelTone.WHITE,
                modifier = m,
            )
        }
        if (forDoctor) add { m ->
            DialTile(
                title = stringResource(R.string.caregiver_today_medicines),
                icon = R.drawable.ic_medicine,
                fraction = fractionOf(summary.medicinesTodayTaken, summary.medicinesTodayPlanned),
                value = summary.medicinesTodayTaken.toString(),
                unit = stringResource(R.string.home_meds_of, summary.medicinesTodayPlanned),
                caption = if (summary.medicinesTodayPlanned == 0) stringResource(R.string.caregiver_nothing_planned) else null,
                spoken = stringResource(R.string.caregiver_today_medicines) + ": " +
                    stringResource(
                        R.string.caregiver_done_of,
                        summary.medicinesTodayTaken,
                        summary.medicinesTodayPlanned,
                    ),
                tone = PanelTone.WHITE,
                modifier = m,
            )
        }
        add { m ->
            DialTile(
                title = stringResource(R.string.caregiver_streak),
                icon = R.drawable.ic_streak_flame,
                fraction = null,
                value = summary.streakDays.toString(),
                unit = null,
                caption = summary.lastSessionDay?.let { day ->
                    stringResource(
                        R.string.caregiver_last_session_on,
                        formatDate(LocalDate.ofEpochDay(day)),
                    )
                } ?: stringResource(R.string.caregiver_never_session),
                spoken = pluralStringResource(
                    R.plurals.home_streak_days,
                    summary.streakDays,
                    summary.streakDays,
                ),
                tone = PanelTone.WHITE,
                modifier = m,
            )
        }
        add { m ->
            DialTile(
                title = stringResource(R.string.caregiver_pain_latest),
                icon = R.drawable.ic_check,
                fraction = summary.latestPainScore?.let { it / 10f },
                value = summary.latestPainScore?.toString()
                    ?: stringResource(R.string.session_stat_pending),
                unit = summary.latestPainScore?.let { stringResource(R.string.caregiver_of_10) },
                caption = if (summary.latestPainScore == null) stringResource(R.string.caregiver_pain_none) else null,
                spoken = stringResource(R.string.caregiver_pain_latest) + ": " +
                    (summary.latestPainScore?.let { score ->
                        stringResource(R.string.caregiver_pain_of_10, score)
                    } ?: stringResource(R.string.caregiver_pain_none)),
                tone = PanelTone.WHITE,
                modifier = m,
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                row.forEach { tile -> tile(Modifier.weight(1f).fillMaxHeight()) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private fun fractionOf(done: Int, planned: Int): Float? =
    if (planned <= 0) null else (done.toFloat() / planned).coerceIn(0f, 1f)

/** The week behind today, as bars against the plan rather than bare fractions. */
@Composable
private fun WeekCard(summary: CaregiverSummary, forDoctor: Boolean) {
    Panel(padding = 0.dp, spacing = 0.dp) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.caregiver_week_title),
                style = MaterialTheme.typography.titleMedium,
            )
            BarRow(
                label = stringResource(R.string.plan_exercises_title),
                value = stringResource(
                    R.string.caregiver_done_of,
                    summary.exercisesWeekDone,
                    summary.exercisesWeekPlanned,
                ),
                fraction = fractionOf(summary.exercisesWeekDone, summary.exercisesWeekPlanned),
            )
            BarRow(
                label = stringResource(R.string.plan_medicines_title),
                value = stringResource(
                    R.string.caregiver_done_of,
                    summary.medicinesWeekTaken,
                    summary.medicinesWeekPlanned,
                ) + (summary.medicineAdherenceWeekPercent?.let { percent ->
                    " (" + stringResource(R.string.caregiver_percent, percent) + ")"
                } ?: ""),
                fraction = fractionOf(summary.medicinesWeekTaken, summary.medicinesWeekPlanned),
            )
            if (forDoctor) {
                SummaryRow(
                    label = stringResource(R.string.doctor_sessions_30d),
                    value = summary.sessionsMonth.toString(),
                )
            }
        }
    }
}

/**
 * Pain on its 0-10 scale: the two weekly averages as bars on the same scale, so a change is
 * visible before it is read. The bar is gold, as pain is on the progress chart, never a red block: red
 * still means stop, and a pain score is a report, not an instruction.
 */
@Composable
private fun PainCard(summary: CaregiverSummary) {
    // The latest score, or that there is none, is on the tile above.
    if (summary.painAverageWeek == null && summary.painAveragePreviousWeek == null) return
    val locale = LocalConfiguration.current.locales[0]
    Panel(padding = 0.dp, spacing = 0.dp) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.caregiver_pain_title),
                style = MaterialTheme.typography.titleMedium,
            )
            summary.painAverageWeek?.let { average ->
                BarRow(
                    label = stringResource(R.string.caregiver_pain_avg_7),
                    value = String.format(locale, "%.1f", average),
                    fraction = (average / 10.0).toFloat().coerceIn(0f, 1f),
                    barColor = StatusColors.partialFill,
                )
            }
            summary.painAveragePreviousWeek?.let { average ->
                BarRow(
                    label = stringResource(R.string.caregiver_pain_avg_prev),
                    value = String.format(locale, "%.1f", average),
                    fraction = (average / 10.0).toFloat().coerceIn(0f, 1f),
                    barColor = StatusColors.partialFill,
                )
            }
            val week = summary.painAverageWeek
            val previous = summary.painAveragePreviousWeek
            if (week != null && previous != null) {
                Text(
                    stringResource(
                        when {
                            abs(week - previous) < 0.05 -> R.string.caregiver_pain_same
                            week < previous -> R.string.caregiver_pain_lower
                            else -> R.string.caregiver_pain_higher
                        },
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (week < previous - 0.05) {
                        StatusColors.good
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
    }
}

/** The current plan, drawn as the patient's Plan cards: moving figure, name, numbers. */
@Composable
private fun PlanCard(patient: DashboardPatient) {
    SectionTitle(stringResource(R.string.doctor_current_plan))
    if (patient.planItems.isEmpty()) {
        FamilyNote(stringResource(R.string.doctor_no_plan))
        return
    }
    patient.planItems.forEach { item ->
        val definition = Exercises.byId(item.exerciseId)
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (definition != null) DemoThumbnail(definition) else IconBadge(R.drawable.ic_nav_exercises)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(exerciseName(item.exerciseId), style = MaterialTheme.typography.titleMedium)
                    val side = if (definition?.oneSided == true) stringResource(sideLabel(item.side)) + " · " else ""
                    Text(
                        side + withHoldTime(
                            pluralStringResource(R.plurals.plan_item_summary, item.sets, item.sets, item.repsPerSet, item.timesPerDay),
                            item.exerciseId,
                            item.holdSeconds,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** The current medicines, with their times, as the patient sees them listed. */
@Composable
private fun MedicinesCard(patient: DashboardPatient) {
    SectionTitle(stringResource(R.string.doctor_current_medicines))
    if (patient.medicines.isEmpty()) {
        FamilyNote(stringResource(R.string.doctor_no_medicines))
        return
    }
    Panel(padding = 0.dp, spacing = 0.dp) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            patient.medicines.forEachIndexed { index, medicine ->
                if (index > 0) HorizontalDivider()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconBadge(R.drawable.ic_medicine, tone = PanelTone.SAGE)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            medicine.name,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        val detail = listOf(
                            medicine.dose.takeIf { it.isNotBlank() },
                            medicine.timesOfDay
                                .map { formatTimeOfDay(it) }
                                .joinToString(", ")
                                .takeIf { it.isNotBlank() },
                        ).filterNotNull().joinToString(" · ")
                        if (detail.isNotBlank()) {
                            Text(
                                detail,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The doctor's exact range-of-motion numbers, under the Progress chart of the same
 * angles: the chart shows the direction, this card the degrees. Custom exercises,
 * which the chart cannot draw, still appear here.
 */
@Composable
private fun RomCard(summary: CaregiverSummary) {
    SectionTitle(stringResource(R.string.doctor_rom_title))
    Panel(padding = 0.dp, spacing = 0.dp) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (summary.romTrends.isEmpty()) {
                Text(
                    stringResource(R.string.doctor_rom_none),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            summary.romTrends.forEach { trend ->
                // One above the other: side by side the long names were broken in mid-word.
                Column {
                    Text(exerciseName(trend.exerciseId), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(
                            R.string.doctor_rom_values,
                            trend.latestAngle.toInt(),
                            trend.earlierAverageAngle.toInt(),
                        ),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
        }
    }
}

// ----- shared pieces ---------------------------------------------------------------------

/** An exercise's name, custom exercises included, as the Plan screen names them. */
@Composable
internal fun exerciseName(exerciseId: String): String =
    CustomExercise.nameOf(exerciseId)
        ?: Exercises.nameRes(exerciseId)?.let { stringResource(it) }
        ?: exerciseId.removePrefix("custom:")

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

/** A labelled figure with its bar under it, in the Level card's bar style. */
@Composable
private fun BarRow(
    label: String,
    value: String,
    fraction: Float?,
    barColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SummaryRow(label, value)
        if (fraction != null) {
            ProgressBar(fraction, color = barColor)
        }
    }
}

/** What is wrong with a code that cannot be one, as exactly as the phone can tell. */
@Composable
private fun inviteCodeProblem(typed: String, @StringRes isAnId: Int): String {
    val length = InviteCode.normalize(typed).length
    return when {
        ShareId.parse(typed, AccountRole.PATIENT) != null -> stringResource(isAnId)
        length != InviteCode.LENGTH -> stringResource(R.string.err_code_length, InviteCode.LENGTH, length)
        else -> stringResource(R.string.err_code_format)
    }
}

@Composable
internal fun InviteCodeField(
    value: String,
    onChange: (String) -> Unit,
    detail: String?,
    formatError: Boolean = false,
    /** Said when a patient's ID was typed instead of a code. */
    @StringRes isAnId: Int = R.string.err_code_is_id,
) {
    PhysioField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(R.string.caregiver_code_label)) },
        isError = formatError,
        supportingText = when {
            formatError -> ({ Text(inviteCodeProblem(value, isAnId)) })
            detail != null -> ({ Text(detail) })
            else -> null
        },
        // Monospace, like the code on the patient's invite card: the two ends of the
        // same code should look like the same code.
        textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun CaregiverMessages(state: CaregiverUiState) {
    state.notice?.let { notice ->
        FamilyNotice(stringResource(notice, state.noticeEmail.orEmpty()))
    }
    state.googleProblem?.let { problem ->
        FamilyWarning(
            stringResource(
                when (problem) {
                    GoogleProblem.NO_ACCOUNT -> R.string.auth_google_no_account
                    GoogleProblem.FAILED -> R.string.auth_google_failed
                    GoogleProblem.DIFFERENT_ACCOUNT -> R.string.auth_google_different_account
                },
            ),
        )
    }
    // A malformed invite code is already said inline under its field; repeating it
    // here would put the same sentence on the screen twice.
    state.error?.let { kind ->
        if (!state.codeFormatError) {
            FamilyWarning(stringResource(backupErrorText(kind, google = false)))
        }
        // The address itself, because a mistyped one is a reason no email ever comes.
        if (kind == SyncErrorKind.EMAIL_NOT_VERIFIED || kind == SyncErrorKind.VERIFY_EMAIL_NOT_SENT) {
            FamilyNote(stringResource(R.string.verify_email_address, state.email))
        }
    }
}
