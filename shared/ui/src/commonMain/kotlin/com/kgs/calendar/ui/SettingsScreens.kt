package com.kgs.calendar.ui

import com.kgs.calendar.data.settings.WidgetWeekSpan
import com.kgs.calendar.ui.platform.PlatformFeatures
import androidx.compose.material.icons.filled.AutoAwesome
import com.kgs.calendar.time.*
import kotlinx.datetime.*
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.kgs.calendar.data.settings.ReminderPresets
import androidx.compose.ui.backhandler.BackHandler
import com.kgs.calendar.ui.platform.LocalPlatformContext
import com.kgs.calendar.ui.platform.PlatformUri
import com.kgs.calendar.ui.platform.appVersionName as platformAppVersionName
import com.kgs.calendar.ui.platform.hasDeviceCalendarPermissions
import com.kgs.calendar.ui.platform.openUrl
import com.kgs.calendar.ui.platform.rememberCreateDocumentLauncher
import com.kgs.calendar.ui.platform.rememberDeviceCalendarPermissionRequest
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.kgs.calendar.ui.platform.appStatusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import com.kgs.calendar.ui.fadingScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Share
import com.kgs.calendar.domain.source.publicCalendarUrl
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewDay
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PhoneIphone
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Info
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.kgs.calendar.ui.res.KgsDrawables
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.kgs.calendar.ui.res.pluralStringResource
import com.kgs.calendar.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.data.isSupportedReadOnlyCalendarUrl
import com.kgs.calendar.data.local.entity.AccountEntity
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.settings.AppColorMode
import com.kgs.calendar.data.settings.AppLanguageMode
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.data.settings.TaskColorMode
import com.kgs.calendar.data.settings.TaskDefaultDates
import com.kgs.calendar.data.settings.WidgetColorMode
import com.kgs.calendar.data.settings.WidgetTaskCreateMode
import com.kgs.calendar.data.settings.WidgetTaskDisplayMode
import com.kgs.calendar.data.settings.WidgetTaskSubtaskDefaultMode
import com.kgs.calendar.data.settings.WidgetThemeMode
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.domain.model.MAX_MULTI_DAY_COUNT
import com.kgs.calendar.domain.model.MIN_MULTI_DAY_COUNT
import com.kgs.calendar.domain.model.MultiDayCountBucket
import com.kgs.calendar.domain.model.SourceType
import com.kgs.calendar.domain.model.coerceMultiDayCount
import com.kgs.calendar.domain.source.CalendarSourceGroupKind
import com.kgs.calendar.domain.source.CalendarSourceGroups
import com.kgs.calendar.domain.source.ReadOnlyFeedStatus
import com.kgs.calendar.domain.source.isAndroidProviderAccount
import com.kgs.calendar.domain.source.isAndroidProviderCollection
import com.kgs.calendar.domain.source.isLocalCollectionHref
import com.kgs.calendar.domain.source.isReadOnlyCollection
import com.kgs.calendar.domain.source.readOnlyFeedStatus
import com.kgs.calendar.ui.layout.SettingsContentMaxWidth
import com.kgs.calendar.ui.layout.centeredMaxWidth
import com.kgs.calendar.ui.layout.currentCalendarWindowLayout
import com.kgs.calendar.ui.layout.largeScreenMaxWidth
import com.kgs.calendar.ui.sources.SourceAvatar
import com.kgs.calendar.ui.sources.displayName
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.Role
import com.kgs.calendar.data.account.SourceImageKeys
import com.kgs.calendar.data.remote.unapprovedDavOrigin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.kgs.calendar.ui.sources.AccountAvatarDialog
import com.kgs.calendar.ui.sources.NewCalendarGroupDialog
import com.kgs.calendar.ui.sources.groupOf
import com.kgs.calendar.ui.sources.avatarColor
import com.kgs.calendar.ui.sources.shownName
import com.kgs.calendar.ui.sources.image
import com.kgs.calendar.ui.sources.label
import com.kgs.calendar.ui.sources.subtitle
import com.kgs.calendar.json.JSONObject
import kotlinx.datetime.DayOfWeek
import com.kgs.calendar.ui.components.ClearableOutlinedTextField as OutlinedTextField
import com.kgs.calendar.ui.platform.appVersionName
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Lightbulb
import com.kgs.calendar.ui.desktop.LocalPaneLayout
import com.kgs.calendar.ui.desktop.PaneSeam
import com.kgs.calendar.ui.desktop.settingsListWidth
import com.kgs.calendar.ui.layout.sideCutoutPadding

@Composable
fun SettingsPage(
    sponsorLinks: SponsorLinks,
    state: CalendarUiState,
    initialDestination: SettingsDestination = SettingsDestination.Main,
    onViewSelected: (CalendarViewMode) -> Unit,
    onThemeSelected: (AppThemeMode) -> Unit,
    onColorModeSelected: (AppColorMode) -> Unit,
    onMonthWidgetThemeSelected: (WidgetThemeMode) -> Unit,
    onMonthWidgetColorModeSelected: (WidgetColorMode) -> Unit,
    onAgendaWidgetThemeSelected: (WidgetThemeMode) -> Unit,
    onAgendaWidgetColorModeSelected: (WidgetColorMode) -> Unit,
    onTasksWidgetThemeSelected: (WidgetThemeMode) -> Unit,
    onTasksWidgetColorModeSelected: (WidgetColorMode) -> Unit,
    onDayWidgetThemeSelected: (WidgetThemeMode) -> Unit,
    onDayWidgetColorModeSelected: (WidgetColorMode) -> Unit,
    onMultiWidgetThemeSelected: (WidgetThemeMode) -> Unit,
    onMultiWidgetColorModeSelected: (WidgetColorMode) -> Unit,
    onMonthWeekSpanSelected: (WidgetWeekSpan) -> Unit,
    onMultiWeekSpanSelected: (WidgetWeekSpan) -> Unit,
    onMultiWidgetMonthPercentChanged: (Int) -> Unit,
    onTasksWidgetDisplayModeSelected: (WidgetTaskDisplayMode) -> Unit,
    onTasksWidgetIncludeOverdueChanged: (Boolean) -> Unit,
    onTasksWidgetCreateModeSelected: (WidgetTaskCreateMode) -> Unit,
    onTasksWidgetSubtaskDefaultModeSelected: (WidgetTaskSubtaskDefaultMode) -> Unit,
    onDayWidgetScaleChanged: (Int) -> Unit,
    onDayWidgetStartHourChanged: (Int) -> Unit,
    onDayWidgetStartAtCurrentHourChanged: (Boolean) -> Unit,
    onLanguageSelected: (AppLanguageMode) -> Unit,
    onTaskColorModeSelected: (TaskColorMode) -> Unit,
    onPriorityAnimationsChanged: (Boolean) -> Unit,
    onOverdueSummaryPriorityAnimationChanged: (Boolean) -> Unit,
    onSubtasksExpandedByDefaultChanged: (Boolean) -> Unit,
    onAutoLoadMapPreviewsChanged: (Boolean) -> Unit,
    onHapticFeedbackChanged: (Boolean) -> Unit,
    onProModeChanged: (Boolean) -> Unit = {},
    onMaxVisibleAllDayItemsChanged: (Int) -> Unit,
    onMultiDaySidebarControlsChanged: (Boolean) -> Unit,
    onMultiDayCountChanged: (MultiDayCountBucket, Int) -> Unit,
    onWeekViewEnabledChanged: (Boolean) -> Unit,
    onFullWeekSwipeEnabledChanged: (Boolean) -> Unit,
    onFocusTitleOnCreateChanged: (Boolean) -> Unit,
    onFirstDayOfWeekSelected: (DayOfWeek) -> Unit,
    onShowCompletedTasksChanged: (Boolean) -> Unit,
    onShowCalendarWeeksChanged: (Boolean) -> Unit,
    onDefaultEventDurationChanged: (Int) -> Unit,
    onDefaultTaskDatesSelected: (TaskDefaultDates) -> Unit,
    onDefaultTaskHasTimeChanged: (Boolean) -> Unit,
    onDefaultEventRemindersChanged: (Set<Int>) -> Unit,
    onDefaultTaskRemindersChanged: (Set<Int>) -> Unit,
    onReminderPresetsChanged: (ReminderPresets) -> Unit = {},
    onTaskStartNotificationsChanged: (Boolean) -> Unit,
    onTaskEndNotificationsChanged: (Boolean) -> Unit,
    onEventStartNotificationsChanged: (Boolean) -> Unit,
    onEventEndNotificationsChanged: (Boolean) -> Unit,
    onDefaultEventCollectionSelected: (String?) -> Unit,
    onDefaultTaskCollectionSelected: (String?) -> Unit,
    onEventFieldOrderChanged: (List<String>) -> Unit,
    onTaskFieldOrderChanged: (List<String>) -> Unit,
    onCollectionsReordered: (List<String>) -> Unit,
    onManualLogin: (String, String, String, (Boolean, String?) -> Unit) -> Unit,
    onBrowserLogin: (String) -> Unit,
    onAddReadOnlyCalendar: (String) -> Unit,
    onAddAndroidCalendars: () -> Unit,
    onDisabledAndroidProviderCalendarsVisibleChanged: (Boolean) -> Unit,
    onUpdateAccount: (String, String, String, String, String?) -> Unit,
    onDeleteAccount: (String, Boolean) -> Unit,
    onApproveAccountOrigin: (String, String) -> Unit = { _, _ -> },
    credentialsReadable: () -> Boolean = { true },
    onResetCredentials: () -> Unit = {},
    onCreateCalDavCalendar: (String, String, Boolean, Boolean) -> Unit,
    onSync: () -> Unit,
    onSyncIntervalChanged: (Int) -> Unit = {},
    onCollectionSettings: (CollectionEntity) -> Unit,
    onRenameCollection: (CollectionEntity, String) -> Unit = { _, _ -> },
    onDeleteLocalCalendar: () -> Unit = {},
    onExportAccount: (String, PlatformUri) -> Unit = { _, _ -> },
    onPickAccountImage: (String, PlatformUri) -> Unit = { _, _ -> },
    onRemoveAccountImage: (String) -> Unit = {},
    onAvatarColorSelected: (String, Int?) -> Unit = { _, _ -> },
    onAddLocalCalendar: () -> Unit = {},
    onGroupSettings: (String) -> Unit = {},
    onCreateGroup: (String) -> String = { "" },
    onRestoreAccountImage: (String) -> Unit = {},
    trashCount: Int = 0,
    onRecentlyDeleted: () -> Unit = {},
    /** "Recently deleted" as the right column's content in two columns. */
    recentlyDeletedPane: (@Composable () -> Unit)? = null,
    problemCount: Int = 0,
    onProblems: () -> Unit = {},
    covered: Boolean = false,
    modifier: Modifier = Modifier,
    onClose: () -> Unit,
) {
    val timelineVisibility = timelineSettingsVisibility(
        weekViewEnabled = state.weekViewEnabled,
        sidebarControlsEnabled = state.multiDaySidebarControlsEnabled,
    )
    val initialNavigationStack = remember(initialDestination) {
        if (initialDestination == SettingsDestination.Main) {
            listOf(SettingsDestination.Main.name)
        } else {
            listOf(SettingsDestination.Main.name, initialDestination.name)
        }
    }
    var navigationStack by rememberSaveable(initialDestination.name) { mutableStateOf(initialNavigationStack) }
    var selectedAccountId by rememberSaveable { mutableStateOf<String?>(null) }
    var eventDurationDialogOpen by remember { mutableStateOf(false) }
    var defaultEventCollectionDialogOpen by remember { mutableStateOf(false) }
    var defaultTaskCollectionDialogOpen by remember { mutableStateOf(false) }
    var deleteAccountCandidateId by remember { mutableStateOf<String?>(null) }
    var purgeRecentlyDeleted by remember(deleteAccountCandidateId) { mutableStateOf(false) }
    var originToApprove by remember { mutableStateOf<Pair<String, String>?>(null) }
    var savedLoginsReadable by remember { mutableStateOf(true) }
    var confirmCredentialsReset by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { savedLoginsReadable = withContext(Dispatchers.Default) { credentialsReadable() } }
    var readOnlyUrl by rememberSaveable { mutableStateOf("") }
    var addServerUrl by rememberSaveable { mutableStateOf("") }
    var addUsername by rememberSaveable { mutableStateOf("") }
    var addPassword by remember { mutableStateOf("") }
    var addAccountError by rememberSaveable { mutableStateOf<String?>(null) }
    var addAccountSubmitting by remember { mutableStateOf(false) }
    var serverDetailsOpen by rememberSaveable { mutableStateOf(false) }
    var accountFieldEdit by remember { mutableStateOf<AccountFieldEdit?>(null) }
    var createServerCalendarOpen by remember { mutableStateOf(false) }
    var accountAvatarOpen by remember { mutableStateOf(false) }
    var newGroupOpen by remember { mutableStateOf(false) }
    var expandedGroupKeys by rememberSaveable { mutableStateOf(listOf<String>()) }
    var navigatingForward by remember { mutableStateOf(true) }
    val statusTop = WindowInsets.appStatusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val currentDestination = remember(navigationStack) {
        runCatching { SettingsDestination.valueOf(navigationStack.last()) }.getOrDefault(SettingsDestination.Main)
    }
    LaunchedEffect(currentDestination) {
        if (currentDestination != SettingsDestination.AddAccount && addPassword.isNotEmpty()) {
            addPassword = ""
        }
    }
    val twoPane = currentCalendarWindowLayout().usesTwoPaneSettings(LocalDensity.current.fontScale)
    val shortcutBindings = com.kgs.calendar.ui.platform.LocalShortcutBindings.current
    val paneDestination = currentDestination.takeUnless { it == SettingsDestination.Main } ?: SettingsDestination.Accounts
    // The section shown beside the main page, highlighted there.
    val openSectionDestination = navigationStack.getOrNull(1)
        ?.let { name -> runCatching { SettingsDestination.valueOf(name) }.getOrNull() }
        ?: SettingsDestination.Accounts
    // Each page keeps its scroll position while it is in the back stack, so going back returns
    // to where the user was; a page opened anew starts at the top.
    val scrollStates = remember { mutableMapOf<SettingsDestination, ScrollState>() }
    fun navigateTo(destination: SettingsDestination) {
        if (currentDestination == SettingsDestination.AddAccount && destination != SettingsDestination.AddAccount) {
            addPassword = ""
        }
        navigatingForward = true
        scrollStates.remove(destination)
        // In two columns the section shown beside the main page is part of the way back.
        val base = if (twoPane && navigationStack.size == 1) navigationStack + paneDestination.name else navigationStack
        navigationStack = base + destination.name
    }
    fun navigateToRoot(destination: SettingsDestination) {
        if (destination != SettingsDestination.AddAccount) addPassword = ""
        navigatingForward = true
        scrollStates.keys.retainAll { it == SettingsDestination.Main }
        navigationStack = listOf(SettingsDestination.Main.name, destination.name)
    }
    fun resetAddAccountForm() {
        addServerUrl = ""
        addUsername = ""
        addPassword = ""
        addAccountError = null
        addAccountSubmitting = false
    }
    fun openAccount(account: AccountEntity) {
        selectedAccountId = account.id
        serverDetailsOpen = false
        navigateTo(SettingsDestination.AccountDetail)
    }
    val context = LocalPlatformContext.current
    var showWhatsNew by rememberSaveable { mutableStateOf(false) }
    if (showWhatsNew) WhatsNewDialog { showWhatsNew = false }
    var exportAccountId by rememberSaveable { mutableStateOf<String?>(null) }
    val exportLauncher = rememberCreateDocumentLauncher("text/calendar") { uri ->
        val accountId = exportAccountId
        exportAccountId = null
        if (uri != null && accountId != null) onExportAccount(accountId, uri)
    }
    fun exportAccount(accountId: String, name: String) {
        exportAccountId = accountId
        exportLauncher("${name.exportFileName()}.ics")
    }
    val calDavValidationFailedText = stringResource(Res.string.caldav_validation_failed)
    val calendarPermissionLauncher = rememberDeviceCalendarPermissionRequest { granted ->
        if (granted) {
            onAddAndroidCalendars()
            navigateToRoot(SettingsDestination.Accounts)
        }
    }
    fun addAndroidCalendarsWithPermission() {
        if (context.hasDeviceCalendarPermissions()) {
            onAddAndroidCalendars()
            navigateToRoot(SettingsDestination.Accounts)
        } else {
            calendarPermissionLauncher()
        }
    }
    fun navigateBack() {
        if (currentDestination == SettingsDestination.AddAccount) addPassword = ""
        navigatingForward = false
        // In two columns a section's own page is the last one: the main page beside it stays.
        val firstPage = if (twoPane) 2 else 1
        if (navigationStack.size > firstPage) navigationStack = navigationStack.dropLast(1) else onClose()
    }
    // The main page opens a section: beside it in two columns, on top of it otherwise.
    fun openSection(destination: SettingsDestination) {
        if (twoPane) navigateToRoot(destination) else navigateTo(destination)
    }
    // While a page covers the settings (Problems), Back belongs to that page.
    BackHandler(enabled = !covered) {
        navigateBack()
    }
    val accounts = state.accounts.ifEmpty { state.account?.let(::listOf).orEmpty() }
    // A source needs attention when it hides device calendars or its subscription delivers nothing.
    fun AccountEntity.needsAttention(): Boolean =
        (isAndroidProviderAccount() && state.hiddenAndroidProviderCalendarNames.isNotEmpty()) ||
            state.collections.any { collection ->
                collection.accountId == id && readOnlyFeedStatus(this, collection).let {
                    it != null && it != ReadOnlyFeedStatus.Empty && it != ReadOnlyFeedStatus.Loading
                }
            }
    // A source's calendars, each with the picture of the group it is in, which may be another source's.
    // A subscription is a single calendar and opens its source's page, which holds its URL.
    @Composable
    fun sourceCalendars(account: AccountEntity): List<SettingsSourceCalendar> =
        state.collections.filter { it.accountId == account.id && it.isVisibleInSettingsCalendarList() }.map { calendar ->
            val group = state.calendarGroups.groupOf(calendar)
            val groupName = group?.displayName()
            val hidden = calendar.href in state.hiddenCollectionHrefs
            val feedStatus = readOnlyFeedStatus(account, calendar)?.takeIf { it != ReadOnlyFeedStatus.Empty && it != ReadOnlyFeedStatus.Loading }
            // The group is named only when the calendar was moved out of its source's group.
            val movedTo = groupName.takeIf { group?.key != CalendarSourceGroups.automaticKey(account, accounts) }
            SettingsSourceCalendar(
                name = calendar.displayName,
                subtitle = listOfNotNull(
                    movedTo,
                    feedStatus?.label(),
                    stringResource(Res.string.calendar_hidden).takeIf { hidden },
                    stringResource(Res.string.calendar_inactive).takeIf { !calendar.isEnabled },
                ).joinToString(" · "),
                dimmed = hidden || !calendar.isEnabled,
                warning = feedStatus != null,
                avatar = {
                    if (group != null) {
                        SourceAvatar(groupName.orEmpty(), group.image(state.sourceImages), 28.dp, group.avatarColor(state.calendarGroupSettings))
                    }
                },
                onClick = { if (account.sourceType == SourceType.ReadOnlyUrl) openAccount(account) else onCollectionSettings(calendar) },
            )
        }
    // On a large screen the main page stays in a left column and the chosen section opens beside
    // it, as in the system settings; the calendars are shown until another section is chosen.
    val pageContent: @Composable ColumnScope.(SettingsDestination) -> Unit = { page ->
        when (page) {
            SettingsDestination.Main -> {
                SettingsGroup {
                    SettingsNavRow(
                        title = stringResource(Res.string.settings_calendars),
                        subtitle = listOf(
                            pluralStringResource(Res.plurals.settings_source_count, accounts.size, accounts.size),
                            state.collections.count { it.isEnabled }.let { pluralStringResource(Res.plurals.settings_calendar_count, it, it) },
                        ).joinToString(" · "),
                        icon = Icons.Default.CalendarMonth,
                        iconColor = SettingsColors.Calendars,
                        warning = accounts.any { it.needsAttention() },
                        selected = twoPane && openSectionDestination == SettingsDestination.Accounts,
                    ) { openSection(SettingsDestination.Accounts) }
                }
                SettingsGroup {
                    SettingsNavRow(
                        title = stringResource(Res.string.settings_general),
                        subtitle = explanation(Res.string.settings_general_summary),
                        icon = Icons.Default.Tune,
                        iconColor = SettingsColors.General,
                        selected = twoPane && openSectionDestination == SettingsDestination.General,
                    ) { openSection(SettingsDestination.General) }
                    SettingsNavRow(
                        title = stringResource(Res.string.settings_views),
                        subtitle = explanation(Res.string.settings_views_summary),
                        icon = Icons.Default.ViewWeek,
                        iconColor = SettingsColors.Views,
                        selected = twoPane && openSectionDestination == SettingsDestination.Views,
                    ) { openSection(SettingsDestination.Views) }
                    SettingsNavRow(
                        title = stringResource(Res.string.settings_new_items),
                        subtitle = explanation(Res.string.settings_new_items_summary),
                        icon = Icons.Default.EditCalendar,
                        iconColor = SettingsColors.NewItems,
                        selected = twoPane && openSectionDestination == SettingsDestination.NewItems,
                    ) { openSection(SettingsDestination.NewItems) }
                    SettingsNavRow(
                        title = stringResource(Res.string.appearance),
                        subtitle = explanation(Res.string.settings_appearance_summary),
                        icon = Icons.Default.Palette,
                        iconColor = SettingsColors.Appearance,
                        selected = twoPane && openSectionDestination == SettingsDestination.Appearance,
                    ) { openSection(SettingsDestination.Appearance) }
                    if (shortcutBindings != null) SettingsNavRow(
                        title = stringResource(Res.string.settings_shortcuts),
                        subtitle = explanation(Res.string.settings_shortcuts_summary),
                        icon = Icons.Default.Keyboard,
                        iconColor = SettingsColors.Shortcuts,
                        selected = twoPane && openSectionDestination == SettingsDestination.KeyboardShortcuts,
                    ) { openSection(SettingsDestination.KeyboardShortcuts) }
                    if (PlatformFeatures.homeScreenWidgets) SettingsNavRow(
                        title = stringResource(Res.string.widgets),
                        subtitle = explanation(Res.string.widget_settings_summary),
                        icon = Icons.Default.Widgets,
                        iconColor = SettingsColors.Widgets,
                        selected = twoPane && openSectionDestination == SettingsDestination.Widgets,
                    ) { openSection(SettingsDestination.Widgets) }
                }
                SettingsGroup {
                    SettingsNavRow(
                        title = stringResource(Res.string.settings_good_to_know),
                        subtitle = explanation(Res.string.settings_good_to_know_summary),
                        icon = Icons.Default.Lightbulb,
                        iconColor = SettingsColors.GoodToKnow,
                        selected = twoPane && openSectionDestination == SettingsDestination.GoodToKnow,
                    ) { openSection(SettingsDestination.GoodToKnow) }
                    SettingsNavRow(
                        title = stringResource(Res.string.recently_deleted),
                        subtitle = if (trashCount > 0) {
                            pluralStringResource(Res.plurals.recently_deleted_items, trashCount, trashCount)
                        } else {
                            explanation(Res.string.recently_deleted_summary_empty)
                        },
                        icon = Icons.Default.Delete,
                        iconColor = SettingsColors.Trash,
                        selected = twoPane && openSectionDestination == SettingsDestination.RecentlyDeleted,
                        onClick = {
                            if (twoPane && recentlyDeletedPane != null) openSection(SettingsDestination.RecentlyDeleted) else onRecentlyDeleted()
                        },
                    )
                }
                SettingsGroup(title = stringResource(Res.string.settings_project)) {
                    SettingsNavRow(
                        title = stringResource(Res.string.whats_new),
                        icon = Icons.Default.AutoAwesome,
                        iconColor = SettingsColors.GoodToKnow,
                        selected = false,
                    ) { showWhatsNew = true }
                    SettingsNavRow(
                        title = stringResource(Res.string.about_kgs_calendar),
                        subtitle = stringResource(Res.string.version_value, appVersionName()),
                        icon = Icons.Default.Info,
                        iconColor = SettingsColors.About,
                        selected = twoPane && openSectionDestination == SettingsDestination.About,
                    ) { openSection(SettingsDestination.About) }
                    SettingsLinkRow(
                        title = stringResource(Res.string.sponsor_project),
                        subtitle = explanation(Res.string.sponsor_project_summary),
                        icon = Icons.Default.Favorite,
                        iconColor = SettingsColors.Sponsor,
                        onClick = { sponsorLinks.open(context, onlyIfNew = false) },
                    )
                    SettingsLinkRow(
                        title = stringResource(Res.string.report_bug),
                        subtitle = explanation(Res.string.report_bug_summary),
                        icon = Icons.Default.BugReport,
                        iconColor = SettingsColors.Bug,
                        onClick = { context.openUrl(BugReportIssuesUrl) },
                    )
                }
            }
            SettingsDestination.About -> {
                AboutIdentityCard()
                SettingsGroup {
                    SettingsLinkRow(
                        title = stringResource(Res.string.source_code),
                        subtitle = "github.com/KGS501/kgs-calendar",
                        icon = Icons.Default.Code,
                        iconColor = SettingsColors.Views,
                        onClick = { context.openUrl(SourceCodeUrl) },
                    )
                    SettingsNavRow(
                        title = stringResource(Res.string.privacy),
                        subtitle = explanation(Res.string.privacy_summary),
                        icon = Icons.Default.Lock,
                        iconColor = SettingsColors.Privacy,
                    ) { navigateTo(SettingsDestination.Privacy) }
                    SettingsLinkRow(
                        title = stringResource(Res.string.release_notes),
                        subtitle = explanation(Res.string.release_notes_summary),
                        icon = Icons.Default.NewReleases,
                        iconColor = SettingsColors.NewItems,
                        onClick = { context.openUrl(ReleasesUrl) },
                    )
                }
            }
            SettingsDestination.Accounts -> {
                val externalAccounts = accounts.filterNot { it.id == UiLocalAccountId }
                val localCollection = state.collections.firstOrNull { it.href.isLocalCollectionHref() }
                SettingsGroup(title = stringResource(Res.string.sources)) {
                    // Sources in their automatic groups (feeds of one website together), each once.
                    // Custom groups only rearrange the sidebar.
                    state.calendarGroups.filter { it.kind != CalendarSourceGroupKind.Custom }.forEach { group ->
                        val groupAccounts = accounts.filter { CalendarSourceGroups.automaticKey(it, accounts) == group.key }
                        if (groupAccounts.isEmpty()) return@forEach
                        key(group.key) {
                            val groupName = group.displayName()
                            val groupImage = group.image(state.sourceImages)
                            val groupColor = group.avatarColor(state.calendarGroupSettings)
                            // One row per group, folding out its calendars. A subscription is a single
                            // calendar: alone it is a row of its own; of a CalDAV account's website it is
                            // listed with that account's calendars; several of one website share a row.
                            val header = (group.owner?.takeIf { it in groupAccounts } ?: groupAccounts.singleOrNull())
                            val members = listOfNotNull(header) + groupAccounts.filter { it != header }
                            val calendars = if (header?.sourceType == SourceType.ReadOnlyUrl) {
                                emptyList()
                            } else {
                                members.flatMap { sourceCalendars(it) }
                            }
                            SettingsSourceRow(
                                title = groupName,
                                subtitle = when {
                                    header == null -> group.subtitle()
                                    header.id == UiLocalAccountId && localCollection?.isEnabled == false -> stringResource(Res.string.calendar_inactive)
                                    else -> header.sourceDescription(state.collections, single = true)
                                },
                                leading = { SourceAvatar(groupName, groupImage, 40.dp, groupColor) },
                                warning = groupAccounts.any { it.needsAttention() },
                                calendars = calendars,
                                expanded = group.key in expandedGroupKeys,
                                onExpandedChange = { open ->
                                    expandedGroupKeys = if (open) expandedGroupKeys + group.key else expandedGroupKeys - group.key
                                },
                                onOpen = { if (header != null) openAccount(header) else onGroupSettings(group.key) },
                            )
                        }
                    }
                }
                SettingsPrimaryAction(
                    label = stringResource(Res.string.add_calendar),
                    icon = Icons.Default.Add,
                ) { navigateTo(SettingsDestination.AddSource) }
                val customGroups = state.calendarGroups.filter { it.kind == CalendarSourceGroupKind.Custom }
                SettingsGroup(
                    title = stringResource(Res.string.calendar_groups),
                    footer = stringResource(Res.string.calendar_groups_help).takeIf { customGroups.isEmpty() },
                ) {
                    customGroups.forEach { group ->
                        key(group.key) {
                            val groupName = group.displayName()
                            SettingsNavRow(
                                title = groupName,
                                subtitle = pluralStringResource(Res.plurals.calendar_group_calendar_count, group.collections.size, group.collections.size),
                                leading = {
                                    SourceAvatar(groupName, group.image(state.sourceImages), 40.dp, group.avatarColor(state.calendarGroupSettings))
                                },
                                onClick = { onGroupSettings(group.key) },
                            )
                        }
                    }
                    SettingsRow(
                        title = stringResource(Res.string.calendar_group_new_title),
                        titleColor = WarmBrown,
                        icon = Icons.Default.Add,
                        onClick = { newGroupOpen = true },
                    )
                }
                if (newGroupOpen) {
                    NewCalendarGroupDialog(
                        onCreate = { name -> onGroupSettings(onCreateGroup(name)) },
                        onDismiss = { newGroupOpen = false },
                    )
                }
                // Only calendars from elsewhere sync; the local calendar alone has nothing to sync.
                if (externalAccounts.isNotEmpty()) SettingsGroup(
                    title = stringResource(Res.string.sync),
                    footer = stringResource(
                        when {
                            PlatformFeatures.isIos -> Res.string.sync_interval_help_ios
                            PlatformFeatures.isWindows -> Res.string.sync_interval_help_windows
                            else -> Res.string.sync_interval_help
                        },
                    ),
                ) {
                    SettingsRow(
                        title = stringResource(Res.string.sync_now),
                        icon = Icons.Default.Refresh,
                        enabled = !state.isBusy,
                        onClick = onSync,
                    )
                    SettingsStepSliderRow(
                        title = stringResource(Res.string.sync_interval),
                        options = SettingsStore.SYNC_INTERVAL_MINUTES,
                        selected = state.syncIntervalMinutes,
                        label = { syncIntervalLabel(it) },
                        onSelected = onSyncIntervalChanged,
                    )
                }
                // One order for groups and calendars: the sidebar shows it, calendar pickers follow it.
                SettingsGroup {
                    SettingsNavRow(
                        title = stringResource(Res.string.calendar_order),
                        subtitle = explanation(Res.string.sidebar_order_summary),
                    ) { navigateTo(SettingsDestination.SidebarOrder) }
                }
            }
            SettingsDestination.AddSource -> {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SourceOptionCard(
                        title = stringResource(Res.string.caldav),
                        leadingIcon = Icons.Default.Cloud,
                        color = SettingsColors.Calendars,
                        chips = listOf(stringResource(Res.string.events) to SourceChipColors.Events, stringResource(Res.string.tasks) to SourceChipColors.Tasks, stringResource(Res.string.source_full_sync) to SourceChipColors.FullSync),
                        examples = listOf(
                            SourceExampleBrand("Nextcloud", Color(0xFF0082C9), iconRes = KgsDrawables.brandNextcloud),
                            SourceExampleBrand("mailbox.org", Color(0xFF76B900), iconRes = KgsDrawables.brandMailbox),
                            SourceExampleBrand("DAVx5", Color(0xFF7CB342), iconRes = KgsDrawables.brandDavx5),
                            SourceExampleBrand("iCloud", Color(0xFF6E6E73), iconRes = KgsDrawables.brandIcloud),
                        ),
                    ) {
                        resetAddAccountForm()
                        navigateTo(SettingsDestination.AddAccount)
                    }
                    if (PlatformFeatures.deviceCalendars) SourceOptionCard(
                        title = stringResource(PlatformFeatures.deviceCalendarsName),
                        leadingIcon = if (PlatformFeatures.isIos) Icons.Default.PhoneIphone else Icons.Default.PhoneAndroid,
                        color = SettingsColors.NewItems,
                        chips = listOf(stringResource(Res.string.events) to SourceChipColors.Events, stringResource(Res.string.source_full_sync) to SourceChipColors.FullSync),
                        examples = if (PlatformFeatures.isIos) {
                            // The accounts of the iPhone's Calendar app.
                            listOf(
                                SourceExampleBrand("iCloud", Color(0xFF6E6E73), iconRes = KgsDrawables.brandIcloud),
                                SourceExampleBrand("Google", Color(0xFF4285F4), iconRes = KgsDrawables.brandGoogleCalendar),
                                SourceExampleBrand("Microsoft", Color(0xFF00A4EF), iconRes = KgsDrawables.brandMicrosoft),
                            )
                        } else {
                            listOf(
                                SourceExampleBrand("Google", Color(0xFF4285F4), iconRes = KgsDrawables.brandGoogleCalendar),
                                SourceExampleBrand("Microsoft", Color(0xFF00A4EF), iconRes = KgsDrawables.brandMicrosoft),
                                SourceExampleBrand("Samsung", Color(0xFF1428A0), iconRes = KgsDrawables.brandSamsung),
                            )
                        },
                    ) {
                        addAndroidCalendarsWithPermission()
                    }
                    SourceOptionCard(
                        title = stringResource(Res.string.subscribe_url),
                        leadingIcon = Icons.Default.Public,
                        color = SettingsColors.Appearance,
                        chips = listOf(stringResource(Res.string.events) to SourceChipColors.Events, stringResource(Res.string.source_read_only) to SourceChipColors.ReadOnly),
                        examples = listOf(
                            SourceExampleBrand("ICS", Color(0xFF7C3AED), imageVector = Icons.Default.Event),
                            SourceExampleBrand("webcal", Color(0xFF0891B2), imageVector = Icons.Default.Link),
                            SourceExampleBrand("public URL", Color(0xFF64748B), imageVector = Icons.Default.Public),
                        ),
                    ) {
                        readOnlyUrl = ""
                        navigateTo(SettingsDestination.AddReadOnly)
                    }
                    // Only one local calendar exists; it can be added again after it was deleted.
                    if (accounts.none { it.id == UiLocalAccountId }) {
                        SourceOptionCard(
                            title = stringResource(Res.string.local_calendar),
                            leadingIcon = Icons.Default.Smartphone,
                            color = SettingsColors.General,
                            chips = listOf(stringResource(Res.string.events) to SourceChipColors.Events, stringResource(Res.string.tasks) to SourceChipColors.Tasks, stringResource(Res.string.source_device_only) to SourceChipColors.DeviceOnly),
                            examples = emptyList(),
                        ) {
                            onAddLocalCalendar()
                            navigateToRoot(SettingsDestination.Accounts)
                        }
                    }
                }
            }
            SettingsDestination.AddAccount -> {
                SettingsForm {
                    OutlinedTextField(
                        value = addServerUrl,
                        onValueChange = {
                            addServerUrl = it
                            addAccountError = null
                        },
                        label = { Text(stringResource(Res.string.caldav_server_url)) },
                        singleLine = true,
                        keyboardOptions = UrlKeyboardOptions,
                        shape = SettingsFieldShape,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CleartextServerWarning(addServerUrl)
                    OutlinedTextField(
                        value = addUsername,
                        onValueChange = {
                            addUsername = it
                            addAccountError = null
                        },
                        label = { Text(stringResource(Res.string.username)) },
                        singleLine = true,
                        keyboardOptions = UsernameKeyboardOptions,
                        shape = SettingsFieldShape,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SecurePasswordField(
                        value = addPassword,
                        onValueChange = {
                            addPassword = it
                            addAccountError = null
                        },
                        label = stringResource(Res.string.password_or_app_password),
                        shape = SettingsFieldShape,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AnimatedVisibility(visible = addAccountError != null) {
                        Text(
                            addAccountError.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsPrimaryAction(
                        label = if (addAccountSubmitting) stringResource(Res.string.checking_connection) else stringResource(Res.string.add),
                        icon = Icons.Default.Check,
                        enabled = addServerUrl.isNotBlank() &&
                            addUsername.isNotBlank() &&
                            addPassword.isNotBlank() &&
                            !addAccountSubmitting &&
                            !state.isBusy,
                    ) {
                        addAccountSubmitting = true
                        addAccountError = null
                        onManualLogin(addServerUrl, addUsername, addPassword) { success, _ ->
                            addAccountSubmitting = false
                            if (success) {
                                resetAddAccountForm()
                                navigateToRoot(SettingsDestination.Accounts)
                            } else {
                                addAccountError = calDavValidationFailedText
                            }
                        }
                    }
                    SettingsSecondaryAction(
                        label = stringResource(Res.string.nextcloud_browser_login),
                        enabled = addServerUrl.isNotBlank() && !state.isBusy,
                    ) {
                        onBrowserLogin(addServerUrl)
                        navigateToRoot(SettingsDestination.Accounts)
                    }
                    SettingsFootnote(stringResource(Res.string.nextcloud_browser_login_help), Modifier.padding(horizontal = 16.dp))
                }
            }
            SettingsDestination.AddReadOnly -> {
                SettingsForm {
                    OutlinedTextField(
                        value = readOnlyUrl,
                        onValueChange = { readOnlyUrl = it },
                        label = { Text(stringResource(Res.string.ics_calendar_url)) },
                        singleLine = true,
                        keyboardOptions = UrlKeyboardOptions,
                        shape = SettingsFieldShape,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsPrimaryAction(
                        label = stringResource(Res.string.add_url),
                        icon = Icons.Default.Add,
                        enabled = isSupportedReadOnlyCalendarUrl(readOnlyUrl),
                    ) {
                        onAddReadOnlyCalendar(readOnlyUrl)
                        readOnlyUrl = ""
                        navigateToRoot(SettingsDestination.Accounts)
                    }
                    SettingsFootnote(stringResource(Res.string.subscribed_readonly_help), Modifier.padding(horizontal = 16.dp))
                }
            }
            SettingsDestination.AccountDetail -> {
                val account = state.accounts.firstOrNull { it.id == selectedAccountId }
                if (account != null) {
                    val isLocalSource = account.id == UiLocalAccountId || account.serverUrl.startsWith(UiLocalCollectionPrefix)
                    val isAndroidSource = account.isAndroidProviderAccount()
                    val isReadOnlySource = account.sourceType == SourceType.ReadOnlyUrl || account.username == "Read-only URL"
                    val isCalDavSource = !isLocalSource && !isAndroidSource && !isReadOnlySource
                    val accountGroup = state.calendarGroups.firstOrNull { it.key == CalendarSourceGroups.automaticKey(account, state.accounts) }
                    val accountName = account.shownName()
                    val accountGroupName = accountGroup?.displayName() ?: accountName
                    val accountGroupImage = accountGroup?.image(state.sourceImages)
                    fun update(
                        name: String = accountName,
                        serverUrl: String = account.serverUrl,
                        username: String = account.username,
                        password: String? = null,
                    ) = onUpdateAccount(account.id, name, serverUrl, username, password)
                    // A subscription is a single calendar, known by that calendar's name as in the
                    // source list; its own source name is not shown anywhere, so "Name" renames the calendar.
                    val feedCalendar = state.collections.takeIf { isReadOnlySource }?.firstOrNull { it.accountId == account.id }
                    val headerName = feedCalendar?.displayName ?: accountName
                    SourceIdentityHeader(
                        name = headerName,
                        description = account.sourceDescription(state.collections, single = true),
                        avatarName = headerName,
                        image = account.image(state.sourceImages),
                        color = account.avatarColor(state.calendarGroupSettings),
                        onAvatarClick = { accountAvatarOpen = true },
                    )
                    if (accountAvatarOpen) {
                        AccountAvatarDialog(
                            account = account,
                            name = headerName,
                            images = state.sourceImages,
                            settings = state.calendarGroupSettings,
                            onPickImage = { uri -> onPickAccountImage(account.id, uri) },
                            onRemoveImage = { onRemoveAccountImage(account.id) },
                            onRestoreImage = { onRestoreAccountImage(account.id) },
                            onColorSelected = { color -> onAvatarColorSelected(SourceImageKeys.account(account.id), color) },
                            onDismiss = { accountAvatarOpen = false },
                        )
                    }
                    SettingsGroup(title = stringResource(Res.string.account_section)) {
                        SettingsEditRow(stringResource(Res.string.name), headerName) {
                            accountFieldEdit = AccountFieldEdit(AccountField.Name, headerName)
                        }
                        if (!isLocalSource && !isAndroidSource) {
                            SettingsEditRow(
                                title = stringResource(if (isReadOnlySource) Res.string.ics_calendar_url else Res.string.server_url),
                                value = account.serverUrl,
                            ) { accountFieldEdit = AccountFieldEdit(AccountField.ServerUrl, account.serverUrl, sendsCredentials = !isReadOnlySource) }
                        }
                        if (isCalDavSource) {
                            SettingsEditRow(stringResource(Res.string.username), account.username) {
                                accountFieldEdit = AccountFieldEdit(AccountField.Username, account.username)
                            }
                            SettingsEditRow(stringResource(Res.string.password), "••••••••") {
                                accountFieldEdit = AccountFieldEdit(AccountField.Password, "")
                            }
                        }
                    }
                    // A subscription is a single calendar; its color, visibility and group are one tap away.
                    if (feedCalendar != null) {
                        SettingsGroup(title = stringResource(Res.string.calendar)) {
                            SettingsNavRow(
                                title = feedCalendar.displayName,
                                subtitle = explanation(Res.string.feed_calendar_settings_summary),
                                leading = {
                                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                                        Box(Modifier.size(14.dp).clip(CircleShape).background(Color(feedCalendar.color)))
                                    }
                                },
                                onClick = { onCollectionSettings(feedCalendar) },
                            )
                        }
                    }
                    // A source's own group is the source itself: its name and picture are edited here.
                    if (accountGroup != null && accountGroup.owner?.id != account.id) {
                        SettingsGroup(title = stringResource(Res.string.calendar_group_choose)) {
                            SettingsNavRow(
                                title = accountGroupName,
                                subtitle = explanation(Res.string.calendar_group_edit_summary),
                                leading = { SourceAvatar(accountGroupName, accountGroupImage, 40.dp, accountGroup.avatarColor(state.calendarGroupSettings)) },
                                onClick = { onGroupSettings(accountGroup.key) },
                            )
                        }
                    }
                    if (isAndroidSource && state.hiddenAndroidProviderCalendarNames.isNotEmpty()) {
                        Box(Modifier.padding(horizontal = 16.dp)) {
                            AndroidProviderDiagnosticsCard(
                                hiddenCalendarNames = state.hiddenAndroidProviderCalendarNames,
                                showDisabledProviderCalendars = state.showDisabledAndroidProviderCalendars,
                                onDisabledProviderCalendarsVisibleChanged = onDisabledAndroidProviderCalendarsVisibleChanged,
                            )
                        }
                    }
                    if (isCalDavSource) {
                        SettingsGroup(title = stringResource(Res.string.server_section)) {
                            SettingsRow(
                                title = stringResource(Res.string.create_server_calendar),
                                titleColor = WarmBrown,
                                icon = Icons.Default.Add,
                                enabled = !state.isBusy,
                                onClick = { createServerCalendarOpen = true },
                            )
                            SettingsRow(
                                title = stringResource(Res.string.caldav_discovery),
                                onClick = { serverDetailsOpen = !serverDetailsOpen },
                            ) {
                                Icon(
                                    Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp).rotateWhen(serverDetailsOpen),
                                )
                            }
                            AnimatedVisibility(
                                visible = serverDetailsOpen,
                                enter = expandVertically(animationSpec = tween(MotionMedium, easing = MotionStandard)) + fadeIn(tween(MotionShort)),
                                exit = shrinkVertically(animationSpec = tween(MotionMedium, easing = MotionStandardAccelerate)) + fadeOut(tween(MotionShort)),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(settingsControlColor())
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    CalendarMetadataRow(stringResource(Res.string.caldav_principal), account.principalUrl ?: stringResource(Res.string.calendar_unknown))
                                    CalendarMetadataRow(stringResource(Res.string.caldav_calendar_home), account.calendarHomeUrl ?: stringResource(Res.string.calendar_unknown))
                                    CalendarMetadataRow(
                                        stringResource(Res.string.caldav_scheduling),
                                        account.capabilitiesJson.toJsonObjectOrNull()?.optBooleanOrNull("supportsScheduling").localizedSupportedUnsupported(),
                                    )
                                }
                            }
                        }
                    }
                    account.syncError.unapprovedDavOrigin()?.let { origin ->
                        SettingsGroup(footer = stringResource(Res.string.source_allow_origin_footer)) {
                            SettingsRow(
                                title = stringResource(Res.string.source_allow_origin, origin),
                                onClick = { originToApprove = account.id to origin },
                            )
                        }
                    }
                    if (!savedLoginsReadable) {
                        SettingsGroup(footer = stringResource(Res.string.credentials_unreadable_body)) {
                            SettingsRow(
                                title = stringResource(Res.string.credentials_retry),
                                onClick = { savedLoginsReadable = credentialsReadable() },
                            )
                            SettingsRow(
                                title = stringResource(Res.string.credentials_reset),
                                titleColor = MaterialTheme.colorScheme.error,
                                onClick = { confirmCredentialsReset = true },
                            )
                        }
                    }
                    SettingsGroup(footer = stringResource(Res.string.export_calendar_footer)) {
                        SettingsRow(
                            title = stringResource(Res.string.export_calendar),
                            leading = {
                                Icon(Icons.Default.FileDownload, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                            },
                            onClick = { exportAccount(account.id, accountName) },
                        )
                    }
                    SettingsGroup(footer = if (isLocalSource) stringResource(Res.string.delete_local_calendar_footer) else null) {
                        SettingsRow(
                            title = stringResource(if (isLocalSource) Res.string.delete_local_calendar else Res.string.remove_source),
                            titleColor = MaterialTheme.colorScheme.error,
                            leading = {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(22.dp))
                            },
                            onClick = { deleteAccountCandidateId = account.id },
                        )
                    }
                    accountFieldEdit?.let { edit ->
                        AccountFieldDialog(
                            edit = edit,
                            onDismiss = { accountFieldEdit = null },
                            onSave = { value ->
                                when (edit.field) {
                                    AccountField.Name -> if (feedCalendar != null) onRenameCollection(feedCalendar, value) else update(name = value)
                                    AccountField.ServerUrl -> update(serverUrl = value)
                                    AccountField.Username -> update(username = value)
                                    AccountField.Password -> update(password = value)
                                }
                                accountFieldEdit = null
                            },
                        )
                    }
                    if (createServerCalendarOpen) {
                        CreateServerCalendarDialog(
                            onDismiss = { createServerCalendarOpen = false },
                            onCreate = { name, events, tasks ->
                                onCreateCalDavCalendar(account.id, name, events, tasks)
                                createServerCalendarOpen = false
                            },
                        )
                    }
                }
            }
            SettingsDestination.Views -> {
                SettingsGroup {
                    SettingsDropdownRow(
                        title = stringResource(Res.string.default_view),
                        options = listOf(CalendarViewMode.Agenda, CalendarViewMode.Day, CalendarViewMode.ThreeDay, CalendarViewMode.Month),
                        selected = state.selectedView,
                        label = { it.localizedLabel(state.weekViewEnabled) },
                        optionIcon = { it.settingsIcon() },
                        onSelected = onViewSelected,
                    )
                    SettingsSegmentedRow(
                        title = stringResource(Res.string.first_day_of_week),
                        options = listOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY, DayOfWeek.SATURDAY),
                        selected = state.firstDayOfWeek,
                        label = { it.localizedWeekdayLabel() },
                        onSelected = onFirstDayOfWeekSelected,
                    )
                }
                SettingsGroup(title = stringResource(Res.string.settings_display)) {
                    SettingsSwitchRow(
                        title = stringResource(Res.string.show_calendar_weeks),
                        checked = state.showCalendarWeeks,
                        onCheckedChange = onShowCalendarWeeksChanged,
                    )
                    SettingsSwitchRow(
                        title = stringResource(Res.string.show_completed_tasks),
                        checked = state.showCompletedTasksInCalendar,
                        onCheckedChange = onShowCompletedTasksChanged,
                    )
                    SettingsSwitchRow(
                        title = stringResource(Res.string.subtasks_expanded),
                        checked = state.subtasksExpandedByDefault,
                        onCheckedChange = onSubtasksExpandedByDefaultChanged,
                    )
                    SettingsSliderRow(
                        title = stringResource(Res.string.all_day_items),
                        subtitle = explanation(Res.string.all_day_items_help),
                        value = state.maxVisibleAllDayItems,
                        range = 0..10,
                        onValueChanged = onMaxVisibleAllDayItemsChanged,
                    )
                }
                SettingsGroup(title = stringResource(Res.string.settings_multi_day)) {
                    SettingsSwitchRow(
                        title = stringResource(Res.string.use_week_view),
                        subtitle = explanation(Res.string.use_week_view_help),
                        checked = state.weekViewEnabled,
                        onCheckedChange = onWeekViewEnabledChanged,
                    )
                    SettingsReveal(visible = timelineVisibility.showFullWeekSwipe) {
                        SettingsSwitchRow(
                            title = stringResource(Res.string.swipe_full_weeks),
                            subtitle = explanation(Res.string.swipe_full_weeks_help),
                            checked = state.fullWeekSwipeEnabled,
                            onCheckedChange = onFullWeekSwipeEnabledChanged,
                        )
                    }
                    SettingsReveal(visible = timelineVisibility.showMultiDayControls) {
                        SettingsSwitchRow(
                            title = stringResource(Res.string.multi_day_sidebar_controls),
                            subtitle = explanation(Res.string.multi_day_sidebar_controls_help),
                            checked = state.multiDaySidebarControlsEnabled,
                            onCheckedChange = onMultiDaySidebarControlsChanged,
                        )
                    }
                    SettingsReveal(visible = timelineVisibility.showMultiDayCount) {
                        // A tablet or unfolded foldable edits its own counts, so the
                        // folded phone screen keeps the values that suit it.
                        val largeScreen = currentCalendarWindowLayout().isLargeScreen
                        val largeScreenNote = if (largeScreen) stringResource(Res.string.multi_day_count_large_screen) else null
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            SettingsSliderRow(
                                title = stringResource(Res.string.multi_day_count_portrait),
                                subtitle = largeScreenNote,
                                value = if (largeScreen) {
                                    state.largePortraitMultiDayCount
                                } else {
                                    state.portraitMultiDayCount
                                }.coerceMultiDayCount(),
                                range = MIN_MULTI_DAY_COUNT..MAX_MULTI_DAY_COUNT,
                                onValueChanged = { count ->
                                    onMultiDayCountChanged(
                                        if (largeScreen) MultiDayCountBucket.LargePortrait else MultiDayCountBucket.Portrait,
                                        count,
                                    )
                                },
                            )
                            SettingsSliderRow(
                                title = stringResource(Res.string.multi_day_count_landscape),
                                subtitle = largeScreenNote,
                                value = if (largeScreen) {
                                    state.largeLandscapeMultiDayCount
                                } else {
                                    state.landscapeMultiDayCount
                                }.coerceMultiDayCount(),
                                range = MIN_MULTI_DAY_COUNT..MAX_MULTI_DAY_COUNT,
                                onValueChanged = { count ->
                                    onMultiDayCountChanged(
                                        if (largeScreen) MultiDayCountBucket.LargeLandscape else MultiDayCountBucket.Landscape,
                                        count,
                                    )
                                },
                            )
                        }
                    }
                }
            }
            SettingsDestination.NewItems -> {
                val eventTargets = remember(state.collections) {
                    state.collections.filter { it.supportsEvents && it.isEnabled && !it.isReadOnlyCollection() }
                }
                val taskTargets = remember(state.collections) {
                    state.collections.filter { it.supportsTasks && it.isEnabled && !it.isReadOnlyCollection() }
                }
                SettingsGroup(title = stringResource(Res.string.events)) {
                    // Common durations in a menu; any other length goes through the dialog.
                    val currentDuration = state.defaultEventDurationMinutes
                    SettingsDropdownRow(
                        title = stringResource(Res.string.duration),
                        options = EventDurationPresets + CustomDurationOption,
                        selected = currentDuration.takeIf { it in EventDurationPresets } ?: CustomDurationOption,
                        label = { minutes ->
                            when {
                                minutes != CustomDurationOption -> minutes.localizedDurationLabel()
                                currentDuration in EventDurationPresets -> stringResource(Res.string.custom_duration_short)
                                else -> currentDuration.localizedDurationLabel()
                            }
                        },
                        onSelected = { minutes ->
                            if (minutes == CustomDurationOption) eventDurationDialogOpen = true else onDefaultEventDurationChanged(minutes)
                        },
                    )
                    if (eventTargets.isNotEmpty()) {
                        SettingsValueRow(
                            title = stringResource(Res.string.default_calendar),
                            value = eventTargets.firstOrNull { it.href == state.defaultEventCollectionHref }?.displayName ?: stringResource(Res.string.automatic),
                            onClick = { defaultEventCollectionDialogOpen = true },
                        )
                    }
                    SettingsReminderEditor(
                        title = stringResource(Res.string.reminders),
                        selected = state.defaultEventReminderMinutes,
                        onSelectedChange = onDefaultEventRemindersChanged,
                    )
                }
                SettingsGroup(title = stringResource(Res.string.tasks)) {
                    // Which dates a new task gets: a switch each for start and end.
                    val dates = state.defaultTaskDates
                    val hasStart = dates == TaskDefaultDates.Start || dates == TaskDefaultDates.StartAndDue
                    val hasEnd = dates == TaskDefaultDates.Due || dates == TaskDefaultDates.StartAndDue
                    fun datesFor(start: Boolean, end: Boolean) = when {
                        start && end -> TaskDefaultDates.StartAndDue
                        start -> TaskDefaultDates.Start
                        end -> TaskDefaultDates.Due
                        else -> TaskDefaultDates.None
                    }
                    SettingsSwitchRow(
                        title = stringResource(Res.string.settings_task_start_date),
                        checked = hasStart,
                        onCheckedChange = { onDefaultTaskDatesSelected(datesFor(it, hasEnd)) },
                    )
                    SettingsSwitchRow(
                        title = stringResource(Res.string.settings_task_end_date),
                        checked = hasEnd,
                        onCheckedChange = { onDefaultTaskDatesSelected(datesFor(hasStart, it)) },
                    )
                    SettingsReveal(visible = state.defaultTaskDates != TaskDefaultDates.None) {
                        SettingsSwitchRow(
                            title = stringResource(Res.string.settings_task_with_time),
                            subtitle = explanation(Res.string.settings_task_with_time_help),
                            checked = state.defaultTaskHasTime,
                            onCheckedChange = onDefaultTaskHasTimeChanged,
                        )
                    }
                    if (taskTargets.isNotEmpty()) {
                        SettingsValueRow(
                            title = stringResource(Res.string.default_list),
                            value = taskTargets.firstOrNull { it.href == state.defaultTaskCollectionHref }?.displayName ?: stringResource(Res.string.automatic),
                            onClick = { defaultTaskCollectionDialogOpen = true },
                        )
                    }
                    SettingsReminderEditor(
                        title = stringResource(Res.string.reminders),
                        selected = state.defaultTaskReminderMinutes,
                        onSelectedChange = onDefaultTaskRemindersChanged,
                    )
                }
                SettingsGroup(title = stringResource(Res.string.reminders)) {
                    ReminderPresetsEditor(
                        presets = state.reminderPresets,
                        onPresetsChange = onReminderPresetsChanged,
                    )
                }
                SettingsGroup(title = stringResource(Res.string.settings_editor)) {
                    SettingsSwitchRow(
                        title = stringResource(Res.string.focus_title_directly),
                        checked = state.focusTitleOnCreate,
                        onCheckedChange = onFocusTitleOnCreateChanged,
                    )
                    SettingsNavRow(
                        title = stringResource(Res.string.event_fields),
                        subtitle = explanation(Res.string.field_order_summary),
                    ) { navigateTo(SettingsDestination.EventFieldOrder) }
                    SettingsNavRow(
                        title = stringResource(Res.string.task_fields),
                        subtitle = explanation(Res.string.field_order_summary),
                    ) { navigateTo(SettingsDestination.TaskFieldOrder) }
                }
            }
            SettingsDestination.Appearance -> {
                SettingsGroup(title = stringResource(Res.string.color_scheme)) {
                    ThemeSwatchPicker(selected = state.themeMode, onSelected = onThemeSelected)
                    SettingsSegmentedRow(
                        title = stringResource(Res.string.color_mode),
                        options = listOf(AppColorMode.Auto, AppColorMode.Light, AppColorMode.Dark),
                        selected = state.colorMode,
                        label = { it.localizedLabel() },
                        onSelected = onColorModeSelected,
                    )
                }
                SettingsGroup(title = stringResource(Res.string.tasks)) {
                    SettingsSegmentedRow(
                        title = stringResource(Res.string.color_source),
                        subtitle = explanation(Res.string.color_source_help),
                        options = listOf(TaskColorMode.Collection, TaskColorMode.Priority),
                        selected = state.taskColorMode,
                        label = {
                            when (it) {
                                TaskColorMode.Collection -> stringResource(Res.string.calendar)
                                TaskColorMode.Priority -> stringResource(Res.string.priority)
                            }
                        },
                        onSelected = onTaskColorModeSelected,
                    )
                    val controls = LocalViewControls.current
                    SettingsSwitchRow(
                        title = stringResource(Res.string.priority_labels),
                        checked = LocalViewOptions.current.priorityLabels,
                        onCheckedChange = { controls?.settings?.setPriorityLabels(it) },
                    )
                    SettingsSwitchRow(
                        title = stringResource(Res.string.priority_animations),
                        subtitle = explanation(Res.string.priority_animations_help),
                        checked = state.priorityAnimationsEnabled,
                        onCheckedChange = onPriorityAnimationsChanged,
                    )
                    SettingsSwitchRow(
                        title = stringResource(Res.string.overdue_summary_priority_animation),
                        subtitle = explanation(Res.string.overdue_summary_priority_animation_help),
                        checked = state.overdueSummaryPriorityAnimationEnabled,
                        onCheckedChange = onOverdueSummaryPriorityAnimationChanged,
                    )
                }
            }
            SettingsDestination.General -> {
                SettingsGroup {
                    val controls = LocalViewControls.current
                    SettingsRow(
                        title = stringResource(Res.string.focus_mode),
                        subtitle = explanation(Res.string.focus_choose),
                        onClick = { controls?.configure(false) },
                    )
                    if (com.kgs.calendar.ui.desktop.LocalCalendarChrome.current != com.kgs.calendar.ui.desktop.CalendarChrome.Desktop) {
                        SettingsSwitchRow(
                            title = stringResource(Res.string.hide_create),
                            subtitle = explanation(Res.string.hide_create_help),
                            checked = LocalViewOptions.current.hideCreateOutsideAgenda,
                            onCheckedChange = { controls?.settings?.setHideCreate(it) },
                        )
                    }
                    SettingsDropdownRow(
                        title = stringResource(Res.string.app_language),
                        options = listOf(AppLanguageMode.System, AppLanguageMode.English, AppLanguageMode.German),
                        selected = state.languageMode,
                        label = { it.localizedLabel() },
                        onSelected = onLanguageSelected,
                    )
                    if (PlatformFeatures.haptics) SettingsSwitchRow(
                        title = stringResource(Res.string.haptic_feedback),
                        checked = state.hapticFeedbackEnabled,
                        onCheckedChange = onHapticFeedbackChanged,
                    )
                    SettingsSwitchRow(
                        title = stringResource(Res.string.pro_mode),
                        subtitle = explanation(Res.string.pro_mode_help),
                        checked = state.proMode,
                        onCheckedChange = onProModeChanged,
                    )
                    SettingsSwitchRow(
                        title = stringResource(Res.string.auto_map_previews),
                        subtitle = explanation(Res.string.auto_map_previews_help),
                        checked = state.autoLoadMapPreviews,
                        onCheckedChange = onAutoLoadMapPreviewsChanged,
                    )
                    com.kgs.calendar.ui.platform.LocalDesktopWindowBehaviour.current?.let { window ->
                        if (window.canOpenAtLogin) {
                            SettingsSwitchRow(
                                title = stringResource(Res.string.desktop_open_at_login),
                                subtitle = explanation(Res.string.desktop_open_at_login_help),
                                checked = window.openAtLogin,
                                onCheckedChange = window::updateOpenAtLogin,
                            )
                        }
                        SettingsSwitchRow(
                            title = stringResource(Res.string.desktop_close_to_tray),
                            subtitle = explanation(Res.string.desktop_close_to_tray_help),
                            checked = window.closeToTray,
                            onCheckedChange = window::updateCloseToTray,
                        )
                    }
                }
            }
            SettingsDestination.Widgets -> {
                SettingsGroup {
                    SettingsNavRow(
                        title = stringResource(Res.string.widget_agenda_name),
                        icon = Icons.Default.ViewAgenda,
                    ) { navigateTo(SettingsDestination.WidgetAgenda) }
                    SettingsNavRow(
                        title = stringResource(Res.string.widget_month_name),
                        icon = Icons.Default.CalendarMonth,
                    ) { navigateTo(SettingsDestination.WidgetMonth) }
                    SettingsNavRow(
                        title = stringResource(Res.string.widget_tasks_name),
                        icon = Icons.Default.TaskAlt,
                    ) { navigateTo(SettingsDestination.WidgetTasks) }
                    SettingsNavRow(
                        title = stringResource(Res.string.widget_day_name),
                        icon = Icons.Default.ViewDay,
                    ) { navigateTo(SettingsDestination.WidgetDay) }
                    SettingsNavRow(
                        title = stringResource(Res.string.widget_multi_name),
                        icon = Icons.Default.Widgets,
                    ) { navigateTo(SettingsDestination.WidgetMulti) }
                }
            }
            SettingsDestination.WidgetAgenda -> {
                WidgetLookGroup(
                    themeMode = state.widgetSettings.agendaWidgetThemeMode,
                    colorMode = state.widgetSettings.agendaWidgetColorMode,
                    onThemeSelected = onAgendaWidgetThemeSelected,
                    onColorModeSelected = onAgendaWidgetColorModeSelected,
                )
            }
            SettingsDestination.WidgetMonth -> {
                WidgetLookGroup(
                    themeMode = state.widgetSettings.monthWidgetThemeMode,
                    colorMode = state.widgetSettings.monthWidgetColorMode,
                    onThemeSelected = onMonthWidgetThemeSelected,
                    onColorModeSelected = onMonthWidgetColorModeSelected,
                )
                SettingsGroup(title = stringResource(Res.string.widget_content)) {
                    WidgetWeekSpanRow(state.widgetSettings.visibleWeeks.month, onMonthWeekSpanSelected)
                }
            }
            SettingsDestination.WidgetTasks -> {
                WidgetLookGroup(
                    themeMode = state.widgetSettings.tasksWidgetThemeMode,
                    colorMode = state.widgetSettings.tasksWidgetColorMode,
                    onThemeSelected = onTasksWidgetThemeSelected,
                    onColorModeSelected = onTasksWidgetColorModeSelected,
                )
                SettingsGroup(title = stringResource(Res.string.widget_content)) {
                    SettingsDropdownRow(
                        title = stringResource(Res.string.tasks_widget_display),
                        options = listOf(WidgetTaskDisplayMode.Planned, WidgetTaskDisplayMode.Unplanned, WidgetTaskDisplayMode.Today),
                        selected = state.widgetSettings.tasksWidgetDisplayMode,
                        singleLineValue = true,
                        label = {
                            stringResource(when (it) {
                                WidgetTaskDisplayMode.Planned -> Res.string.tasks_widget_planned
                                WidgetTaskDisplayMode.Unplanned -> Res.string.tasks_widget_unplanned
                                WidgetTaskDisplayMode.Today -> Res.string.today
                            })
                        },
                        onSelected = onTasksWidgetDisplayModeSelected,
                    )
                    SettingsReveal(visible = state.widgetSettings.tasksWidgetDisplayMode == WidgetTaskDisplayMode.Today) {
                        SettingsSwitchRow(
                            title = stringResource(Res.string.include_overdue_tasks),
                            checked = state.widgetSettings.tasksWidgetIncludeOverdue,
                            onCheckedChange = onTasksWidgetIncludeOverdueChanged,
                        )
                    }
                    SettingsDropdownRow(
                        title = stringResource(Res.string.tasks_widget_plus_action),
                        options = listOf(WidgetTaskCreateMode.Today, WidgetTaskCreateMode.Unplanned),
                        selected = state.widgetSettings.tasksWidgetCreateMode,
                        label = { it.localizedLabel() },
                        onSelected = onTasksWidgetCreateModeSelected,
                    )
                    SettingsDropdownRow(
                        title = stringResource(Res.string.tasks_widget_subtasks_default),
                        options = listOf(
                            WidgetTaskSubtaskDefaultMode.FollowApp,
                            WidgetTaskSubtaskDefaultMode.Open,
                            WidgetTaskSubtaskDefaultMode.Closed,
                        ),
                        selected = state.widgetSettings.tasksWidgetSubtaskDefaultMode,
                        label = { it.localizedLabel() },
                        onSelected = onTasksWidgetSubtaskDefaultModeSelected,
                    )
                }
            }
            SettingsDestination.WidgetDay -> {
                WidgetLookGroup(
                    themeMode = state.widgetSettings.dayWidgetThemeMode,
                    colorMode = state.widgetSettings.dayWidgetColorMode,
                    onThemeSelected = onDayWidgetThemeSelected,
                    onColorModeSelected = onDayWidgetColorModeSelected,
                )
                SettingsGroup(title = stringResource(Res.string.widget_content)) {
                    SettingsSliderRow(
                        title = stringResource(Res.string.day_widget_scale),
                        value = state.widgetSettings.dayWidgetScalePercent,
                        valueLabel = { "$it%" },
                        range = SettingsStore.MIN_DAY_WIDGET_SCALE_PERCENT..SettingsStore.MAX_DAY_WIDGET_SCALE_PERCENT,
                        step = 5,
                        onValueChanged = onDayWidgetScaleChanged,
                    )
                    SettingsSwitchRow(
                        title = stringResource(Res.string.day_widget_start_current_hour),
                        subtitle = explanation(Res.string.day_widget_start_current_hour_help),
                        checked = state.widgetSettings.dayWidgetStartAtCurrentHour,
                        onCheckedChange = onDayWidgetStartAtCurrentHourChanged,
                    )
                    SettingsReveal(visible = !state.widgetSettings.dayWidgetStartAtCurrentHour) {
                        SettingsSliderRow(
                            title = stringResource(Res.string.day_widget_start_hour),
                            value = state.widgetSettings.dayWidgetStartHour,
                            valueLabel = { "${it.toString().padStart(2, '0')}:00" },
                            range = 0..23,
                            onValueChanged = onDayWidgetStartHourChanged,
                        )
                    }
                }
            }
            SettingsDestination.WidgetMulti -> {
                WidgetLookGroup(
                    themeMode = state.widgetSettings.multiWidgetThemeMode,
                    colorMode = state.widgetSettings.multiWidgetColorMode,
                    onThemeSelected = onMultiWidgetThemeSelected,
                    onColorModeSelected = onMultiWidgetColorModeSelected,
                )
                SettingsGroup(title = stringResource(Res.string.widget_content)) {
                    WidgetWeekSpanRow(state.widgetSettings.visibleWeeks.multi, onMultiWeekSpanSelected)
                    SettingsSliderRow(
                        title = stringResource(Res.string.multi_widget_split),
                        subtitle = explanation(Res.string.multi_widget_split_help),
                        value = state.widgetSettings.multiWidgetMonthPercent,
                        valueLabel = { "$it% / ${100 - it}%" },
                        range = SettingsStore.MIN_MULTI_WIDGET_MONTH_PERCENT..SettingsStore.MAX_MULTI_WIDGET_MONTH_PERCENT,
                        step = 5,
                        onValueChanged = onMultiWidgetMonthPercentChanged,
                    )
                }
            }
            SettingsDestination.Privacy -> PrivacyPolicyPage()
            SettingsDestination.EventFieldOrder -> {
                SettingsListSection(footer = stringResource(Res.string.field_order_help)) {
                    FieldOrderList(
                        fields = state.eventFieldOrder,
                        onChanged = onEventFieldOrderChanged,
                    )
                }
            }
            SettingsDestination.SidebarOrder -> {
                SettingsListSection(footer = stringResource(Res.string.sidebar_order_help)) {
                    SidebarOrderEditor(
                        state = state,
                        accounts = accounts,
                        onCollectionsReordered = onCollectionsReordered,
                        onCollectionClick = onCollectionSettings,
                    )
                }
            }
            SettingsDestination.TaskFieldOrder -> {
                SettingsListSection(footer = stringResource(Res.string.field_order_help)) {
                    FieldOrderList(
                        fields = state.taskFieldOrder,
                        onChanged = onTaskFieldOrderChanged,
                    )
                }
            }
            // Its own list, see SettingsSubpages.
            SettingsDestination.RecentlyDeleted -> Unit
            SettingsDestination.KeyboardShortcuts -> shortcutBindings?.let { KeyboardShortcutsSettings(it) }
            SettingsDestination.GoodToKnow -> GoodToKnowSettings()
        }
    }
    @Composable
    fun SettingsPageColumn(page: SettingsDestination) {
        val scrollState = scrollStates.getOrPut(page) { ScrollState(0) }
        val scrollHost = remember(scrollState) { ReorderScrollHost(scrollState) }
        CompositionLocalProvider(LocalReorderScrollHost provides scrollHost) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    // Fields stay above the keyboard. The page already ends above the navigation bar, and the main
                    // list has no fields, so it stays put while one beside it is typed in.
                    .then(
                        if (page == SettingsDestination.Main) Modifier
                        else Modifier.windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)),
                    )
                    .onGloballyPositioned { scrollHost.viewport = it.boundsInWindow() }
                    .fadingScroll(scrollState)
                    .padding(top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                pageContent(page)
                Spacer(Modifier.height(navBottom + 12.dp))
            }
        }
    }
    @Composable
    fun SettingsSubpages(destination: SettingsDestination) {
        AnimatedContent(
            targetState = destination,
            transitionSpec = {
                if (navigatingForward) {
                    (slideInHorizontally(tween(MotionMedium, easing = MotionStandard)) { it / 5 } + fadeIn(tween(MotionMedium))) togetherWith
                        (slideOutHorizontally(tween(MotionShort, easing = MotionStandardAccelerate)) { -it / 5 } + fadeOut(tween(MotionShort)))
                } else {
                    (slideInHorizontally(tween(MotionMedium, easing = MotionStandard)) { -it / 5 } + fadeIn(tween(MotionMedium))) togetherWith
                        (slideOutHorizontally(tween(MotionShort, easing = MotionStandardAccelerate)) { it / 5 } + fadeOut(tween(MotionShort)))
                }
            },
            label = "settingsSubpage",
        ) { page ->
            if (page == SettingsDestination.RecentlyDeleted && recentlyDeletedPane != null) {
                recentlyDeletedPane()
            } else {
                SettingsPageColumn(page)
            }
        }
    }
    Surface(
        modifier = modifier
            .fillMaxSize()
            .zIndex(40f),
        color = MaterialTheme.colorScheme.background,
    ) {
        if (twoPane) {
            val panes = LocalPaneLayout.current
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = statusTop + 8.dp, bottom = navBottom),
            ) {
                val totalWidth = maxWidth
                Row(Modifier.fillMaxSize()) {
                    // The seam between the columns can be dragged to share the width differently.
                    Column(Modifier.settingsListWidth(panes, totalWidth)) {
                        SettingsTopBar(
                            title = SettingsDestination.Main.localizedTitle(),
                            onBack = onClose,
                            trailing = { SettingsProblemsButton(count = problemCount, onClick = onProblems) },
                        )
                        SettingsPageColumn(SettingsDestination.Main)
                    }
                    PaneSeam(
                        onDrag = { delta -> panes.dragSettingsList(delta, totalWidth.value) },
                        onDragEnd = panes::commit,
                    )
                    Column(Modifier.weight(1f)) {
                        // A section's own page has no back arrow: its left column entry is still there.
                        SettingsTopBar(
                            title = paneDestination.localizedTitle(),
                            onBack = if (navigationStack.size > 2) ::navigateBack else null,
                        )
                        SettingsSubpages(paneDestination)
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .sideCutoutPadding()
                    .centeredMaxWidth(largeScreenMaxWidth(SettingsContentMaxWidth))
                    .padding(top = statusTop + 8.dp, bottom = navBottom),
            ) {
                SettingsTopBar(
                    title = currentDestination.localizedTitle(),
                    onBack = ::navigateBack,
                    trailing = { SettingsProblemsButton(count = problemCount, onClick = onProblems) },
                )
                SettingsSubpages(currentDestination)
            }
        }
    }

    if (eventDurationDialogOpen) {
        EventDurationDialog(
            currentMinutes = state.defaultEventDurationMinutes,
            onSelected = {
                onDefaultEventDurationChanged(it)
                eventDurationDialogOpen = false
            },
            onDismiss = { eventDurationDialogOpen = false },
        )
    }
    if (defaultEventCollectionDialogOpen) {
        CollectionSelectionDialog(
            title = appString(Res.string.default_calendar),
            selectedHref = state.defaultEventCollectionHref,
            collections = state.collections.filter { it.supportsEvents && it.isEnabled && !it.isReadOnlyCollection() },
            hiddenCollectionHrefs = state.collectionVisibility.hrefsHidingEvents,
            onSelected = {
                onDefaultEventCollectionSelected(it)
                defaultEventCollectionDialogOpen = false
            },
            onDismiss = { defaultEventCollectionDialogOpen = false },
        )
    }
    if (defaultTaskCollectionDialogOpen) {
        CollectionSelectionDialog(
            title = appString(Res.string.default_list),
            selectedHref = state.defaultTaskCollectionHref,
            collections = state.collections.filter { it.supportsTasks && it.isEnabled && !it.isReadOnlyCollection() },
            hiddenCollectionHrefs = state.collectionVisibility.hrefsHidingTasks,
            onSelected = {
                onDefaultTaskCollectionSelected(it)
                defaultTaskCollectionDialogOpen = false
            },
            onDismiss = { defaultTaskCollectionDialogOpen = false },
        )
    }
    deleteAccountCandidateId?.let { accountId ->
        val local = accountId == UiLocalAccountId
        // Removing a source drops its changes that haven't reached the server yet.
        val unsentChanges = state.pendingMutationItems.count { it.accountId == accountId }
        val exportName = accounts.firstOrNull { it.id == accountId }?.shownName().orEmpty()
        KgsAlertDialog(
            onDismissRequest = { deleteAccountCandidateId = null },
            title = { Text(stringResource(if (local) Res.string.delete_local_calendar_question else Res.string.remove_source_question)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(if (local) Res.string.delete_local_calendar_body else Res.string.remove_source_body))
                    if (local) Text(stringResource(Res.string.delete_local_calendar_export_hint))
                    if (!local) {
                        Text(stringResource(Res.string.remove_source_trash_note))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(value = purgeRecentlyDeleted, role = Role.Checkbox) { purgeRecentlyDeleted = it },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Checkbox(checked = purgeRecentlyDeleted, onCheckedChange = null)
                            Text(stringResource(Res.string.remove_source_purge_trash))
                        }
                    }
                    if (!local && unsentChanges > 0) {
                        Text(
                            pluralStringResource(Res.plurals.remove_source_unsent_changes, unsentChanges, unsentChanges),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                DialogConfirmButton(
                    text = stringResource(if (local) Res.string.delete else Res.string.remove),
                    destructive = true,
                    onClick = {
                        if (local) onDeleteLocalCalendar() else onDeleteAccount(accountId, purgeRecentlyDeleted)
                        deleteAccountCandidateId = null
                        navigateBack()
                    },
                )
            },
            dismissButton = {
                Row {
                    if (local) {
                        TextButton(onClick = {
                            deleteAccountCandidateId = null
                            exportAccount(accountId, exportName)
                        }) {
                            Text(stringResource(Res.string.export_first))
                        }
                    } else if (unsentChanges > 0) {
                        TextButton(onClick = {
                            deleteAccountCandidateId = null
                            onSync()
                        }) {
                            Text(stringResource(Res.string.sync_now))
                        }
                    }
                    TextButton(onClick = { deleteAccountCandidateId = null }) {
                        Text(stringResource(Res.string.cancel))
                    }
                }
            },
        )
    }
    originToApprove?.let { (accountId, origin) ->
        val server = accounts.firstOrNull { it.id == accountId }?.serverUrl.orEmpty()
        KgsAlertDialog(
            onDismissRequest = { originToApprove = null },
            title = { Text(stringResource(Res.string.origin_approval_title)) },
            text = { Text(stringResource(Res.string.origin_approval_body, server, origin)) },
            confirmButton = {
                DialogConfirmButton(
                    text = stringResource(Res.string.origin_approval_allow),
                    onClick = {
                        originToApprove = null
                        onApproveAccountOrigin(accountId, origin)
                    },
                )
            },
            dismissButton = {
                TextButton(onClick = { originToApprove = null }) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
    if (confirmCredentialsReset) {
        KgsAlertDialog(
            onDismissRequest = { confirmCredentialsReset = false },
            title = { Text(stringResource(Res.string.credentials_reset_question)) },
            text = { Text(stringResource(Res.string.credentials_reset_body)) },
            confirmButton = {
                DialogConfirmButton(
                    text = stringResource(Res.string.credentials_reset),
                    destructive = true,
                    onClick = {
                        confirmCredentialsReset = false
                        onResetCredentials()
                        savedLoginsReadable = true
                    },
                )
            },
            dismissButton = {
                TextButton(onClick = { confirmCredentialsReset = false }) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
}

private fun String.exportFileName(): String =
    replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").trim().ifBlank { "calendar" }

private val SettingsFieldShape = RoundedCornerShape(16.dp)
private val EventDurationPresets = listOf(15, 30, 45, 60, 90, 120)
private const val CustomDurationOption = -1

/** What a source is, shown under its name: its address, its kind, or why a subscription is empty. */
@Composable
private fun AccountEntity.sourceDescription(collections: List<CollectionEntity>, single: Boolean): String = when {
    id == UiLocalAccountId -> stringResource(Res.string.local_source)
    isAndroidProviderAccount() -> stringResource(PlatformFeatures.deviceCalendarsName)
    sourceType == SourceType.ReadOnlyUrl || username == "Read-only URL" ->
        collections.firstOrNull { it.accountId == id }
            ?.let { readOnlyFeedStatus(this, it) }
            ?.label()
            ?: if (single) stringResource(Res.string.read_only_url) else serverUrl.withoutScheme()
    else -> serverUrl.withoutScheme()
}

/** `https://www.example.com/feed/` → `example.com/feed`, short enough for one line. */
private fun String.withoutScheme(): String =
    substringAfter("://").removePrefix("www.").trimEnd('/')

@Composable
private fun syncIntervalLabel(minutes: Int): String = when {
    minutes >= 24 * 60 -> stringResource(Res.string.sync_daily)
    minutes == 60 -> stringResource(Res.string.sync_hourly)
    minutes > 60 -> stringResource(Res.string.sync_every_hours, minutes / 60)
    else -> stringResource(Res.string.sync_every_minutes, minutes)
}

/** A row that appears and disappears with the setting it depends on. */
@Composable
private fun ColumnScope.SettingsReveal(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(MotionMedium, easing = MotionStandard)) +
            expandVertically(animationSpec = tween(MotionMedium, easing = MotionStandard)),
        exit = fadeOut(animationSpec = tween(120, easing = MotionStandardAccelerate)) +
            shrinkVertically(animationSpec = tween(160, easing = MotionStandardAccelerate)),
    ) {
        content()
    }
}

/** A titled block of form fields on the page background. */
@Composable
private fun SettingsForm(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (title != null) {
            Text(
                title,
                color = WarmBrown,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp),
            )
        }
        content()
    }
}

/** A titled list that draws its own rounded rows, such as the reorderable calendar list. */
@Composable
private fun SettingsListSection(title: String? = null, footer: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (title != null) {
            Text(
                title,
                color = WarmBrown,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )
        }
        content()
        if (footer != null) {
            SettingsFootnote(footer, Modifier.padding(top = 8.dp))
        }
    }
}

/** An outlined, full-width button for a page's second action. */
@Composable
private fun SettingsSecondaryAction(
    label: String,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(28.dp),
        border = null,
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = settingsControlColor(),
            contentColor = WarmBrown,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(52.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

/** A row that opens a web page. */
@Composable
private fun SettingsLinkRow(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    subtitle: String? = null,
    iconColor: Color? = null,
) {
    SettingsRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        iconColor = iconColor,
        onClick = onClick,
    ) {
        Icon(
            Icons.AutoMirrored.Filled.OpenInNew,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(20.dp),
        )
    }
}

/** The calendar icon is a tappable fourth stop, distinct from the three numeric week counts. */
@Composable
private fun WidgetWeekSpanRow(selected: WidgetWeekSpan, onSelected: (WidgetWeekSpan) -> Unit) {
    val spans = listOf(WidgetWeekSpan.Two, WidgetWeekSpan.Three, WidgetWeekSpan.Four, WidgetWeekSpan.FullMonth)
    val labels = spans.map { span ->
        val count = span.weeks
        if (count == null) appString(Res.string.widget_full_month) else appString(Res.string.widget_weeks_count, count)
    }
    SettingsSliderRow(
        title = stringResource(Res.string.widget_visible_weeks),
        value = spans.indexOf(selected),
        range = spans.indices,
        onValueChanged = { onSelected(spans[it]) },
        endIcon = Icons.Default.CalendarMonth,
        valueLabel = { labels[it] },
    )
}

/** A widget's color scheme and light or dark mode. */
@Composable
private fun WidgetLookGroup(
    themeMode: WidgetThemeMode,
    colorMode: WidgetColorMode,
    onThemeSelected: (WidgetThemeMode) -> Unit,
    onColorModeSelected: (WidgetColorMode) -> Unit,
) {
    SettingsGroup(title = stringResource(Res.string.widget_look)) {
        SettingsDropdownRow(
            title = stringResource(Res.string.color_scheme),
            options = listOf(
                WidgetThemeMode.FollowApp,
                WidgetThemeMode.KgsBlue,
                WidgetThemeMode.KgsWarm,
                WidgetThemeMode.KgsFresh,
                WidgetThemeMode.SystemDynamic,
            ),
            selected = themeMode,
            label = { it.localizedLabel() },
            onSelected = onThemeSelected,
        )
        SettingsDropdownRow(
            title = stringResource(Res.string.color_mode),
            options = listOf(WidgetColorMode.FollowApp, WidgetColorMode.FollowOs, WidgetColorMode.Light, WidgetColorMode.Dark),
            selected = colorMode,
            label = { it.localizedLabel() },
            onSelected = onColorModeSelected,
        )
    }
}

private fun Modifier.rotateWhen(rotated: Boolean): Modifier = rotate(if (rotated) 90f else 0f)

@Composable
fun ProblemsPage(
    problems: List<ProblemItem>,
    onEventClick: (EventEntity) -> Unit,
    onTaskClick: (TaskEntity) -> Unit,
    onClose: () -> Unit,
    onResolveConflict: (resourceHref: String, keepLocal: Boolean) -> Unit = { _, _ -> },
    resolvingConflicts: Set<String> = emptySet(),
) {
    val statusTop = WindowInsets.appStatusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(90f),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .sideCutoutPadding()
                .centeredMaxWidth(largeScreenMaxWidth(SettingsContentMaxWidth))
                .fillMaxSize()
                .padding(top = statusTop + 8.dp, bottom = navBottom),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconButton(onClick = onClose, modifier = Modifier.size(40.dp).desktopTooltip(stringResource(Res.string.back))) {
                    Icon(Icons.Default.ArrowBack, contentDescription = stringResource(Res.string.back), tint = WarmInk, modifier = Modifier.size(25.dp))
                }
                Text(
                    stringResource(Res.string.problems),
                    color = WarmInk,
                    fontSize = 24.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .fadingScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (problems.isEmpty()) {
                    Box(Modifier.clip(SettingsGroupShape)) {
                        SettingsInfoRow(stringResource(Res.string.no_problems), stringResource(Res.string.all_synced))
                    }
                } else {
                    problems.forEach { problem -> key(problem.id) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(SettingsControlShape)
                                .clickable(
                                    enabled = problem.target != null,
                                    onClick = {
                                        when (val target = problem.target) {
                                            is ProblemTarget.Event -> onEventClick(target.event)
                                            is ProblemTarget.Task -> onTaskClick(target.task)
                                            null -> Unit
                                        }
                                    },
                                ),
                            shape = SettingsControlShape,
                            color = settingsControlColor(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = SyncPendingOrange,
                                    modifier = Modifier.size(22.dp),
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        problem.title,
                                        color = WarmInk,
                                        fontSize = 14.sp,
                                        lineHeight = 18.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        problem.body,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                    )
                                    problem.conflictResourceHref?.let { href ->
                                        // Feedback right away: settling can wait for a running sync.
                                        val resolving = href in resolvingConflicts
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            TextButton(enabled = !resolving, onClick = { onResolveConflict(href, true) }) {
                                                Text(stringResource(Res.string.sync_conflict_keep_mine))
                                            }
                                            TextButton(enabled = !resolving, onClick = { onResolveConflict(href, false) }) {
                                                Text(stringResource(Res.string.sync_conflict_use_server))
                                            }
                                            if (resolving) CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp), color = WarmBrown, strokeWidth = 2.dp,
                                            )
                                        }
                                    }
                                }
                                if (problem.target != null) {
                                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    } }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SettingsTopBar(
    title: String,
    onBack: (() -> Unit)?,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp).desktopTooltip(stringResource(Res.string.back))) {
                Icon(
                    Icons.Default.ArrowBack,
                    contentDescription = stringResource(Res.string.back),
                    tint = WarmInk,
                    modifier = Modifier.size(24.dp),
                )
            }
        } else {
            Spacer(Modifier.width(8.dp))
        }
        var overflow by remember(title) { mutableStateOf(false) }
        val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
        Text(
            title,
            color = WarmInk,
            fontSize = 24.sp,
            lineHeight = 30.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            onTextLayout = { overflow = it.didOverflowWidth },
            modifier = Modifier.weight(1f).then(
                if (overflow) Modifier.horizontalEdgeFade(24.dp, fadeStart = rtl, fadeEnd = !rtl) else Modifier,
            ),
        )
        trailing()
    }
}

@Composable
private fun SettingsDestination.localizedTitle(): String = when (this) {
    SettingsDestination.Main -> stringResource(Res.string.settings)
    SettingsDestination.Accounts -> stringResource(Res.string.settings_calendars)
    SettingsDestination.AddSource -> stringResource(Res.string.add_calendar)
    SettingsDestination.AddAccount -> stringResource(Res.string.caldav_account)
    SettingsDestination.AddReadOnly -> stringResource(Res.string.read_only_calendar)
    SettingsDestination.AccountDetail -> stringResource(Res.string.edit_source)
    SettingsDestination.Views -> stringResource(Res.string.settings_views)
    SettingsDestination.NewItems -> stringResource(Res.string.settings_new_items)
    SettingsDestination.Appearance -> stringResource(Res.string.appearance)
    SettingsDestination.General -> stringResource(Res.string.settings_general)
    SettingsDestination.Widgets -> stringResource(Res.string.widgets)
    SettingsDestination.WidgetAgenda -> stringResource(Res.string.widget_agenda_name)
    SettingsDestination.WidgetMonth -> stringResource(Res.string.widget_month_name)
    SettingsDestination.WidgetTasks -> stringResource(Res.string.widget_tasks_name)
    SettingsDestination.WidgetMulti -> stringResource(Res.string.widget_multi_name)
    SettingsDestination.WidgetDay -> stringResource(Res.string.widget_day_name)
    SettingsDestination.Privacy -> stringResource(Res.string.privacy)
    SettingsDestination.About -> stringResource(Res.string.about_kgs_calendar)
    SettingsDestination.EventFieldOrder -> stringResource(Res.string.event_fields)
    SettingsDestination.TaskFieldOrder -> stringResource(Res.string.task_fields)
    SettingsDestination.SidebarOrder -> stringResource(Res.string.calendar_order)
    SettingsDestination.RecentlyDeleted -> stringResource(Res.string.recently_deleted)
    SettingsDestination.KeyboardShortcuts -> stringResource(Res.string.settings_shortcuts)
    SettingsDestination.GoodToKnow -> stringResource(Res.string.settings_good_to_know)
}

@Composable
private fun PrivacyPolicyPage() {
    val context = LocalPlatformContext.current
    SettingsGroup {
        SettingsLinkRow(
            title = stringResource(Res.string.open_privacy_policy),
            icon = Icons.Default.Lock,
            onClick = { context.openUrl(PrivacyPolicyUrl) },
        )
    }
    SettingsGroup {
        PrivacyTextRow(
            title = stringResource(Res.string.privacy_storage_title),
            body = stringResource(
                when {
                    PlatformFeatures.isIos -> Res.string.privacy_storage_body_ios
                    PlatformFeatures.isWindows -> Res.string.privacy_storage_body_windows
                    else -> Res.string.privacy_storage_body
                },
            ),
        )
        PrivacyTextRow(
            title = stringResource(Res.string.privacy_sync_title),
            body = stringResource(
                when {
                    PlatformFeatures.isIos -> Res.string.privacy_sync_body_ios
                    PlatformFeatures.isWindows -> Res.string.privacy_sync_body_windows
                    else -> Res.string.privacy_sync_body
                },
            ),
        )
        PrivacyTextRow(
            title = stringResource(Res.string.privacy_location_title),
            body = stringResource(if (PlatformFeatures.isWindows) Res.string.privacy_location_body_windows else Res.string.privacy_location_body),
        )
        PrivacyTextRow(
            title = stringResource(Res.string.privacy_delete_title),
            body = stringResource(PlatformFeatures.privacyDeleteBody),
        )
    }
}

private const val PrivacyPolicyUrl = "https://kgs501.github.io/kgs-calendar/"
private const val BugReportIssuesUrl = "https://github.com/KGS501/kgs-calendar/issues"
private const val SourceCodeUrl = "https://github.com/KGS501/kgs-calendar"
private const val ReleasesUrl = "https://github.com/KGS501/kgs-calendar/releases"

/**
 * The muted colors of the settings areas' icons: each area is recognizable at a glance, while the
 * soft tint keeps the page calm.
 */
private object SettingsColors {
    val Calendars = Color(0xFF4F6D9A)
    val Views = Color(0xFF6A6FA8)
    val NewItems = Color(0xFF5E8C6A)
    val Appearance = Color(0xFF8C6A9E)
    val General = Color(0xFF5F7682)
    val Widgets = Color(0xFFB0785A)
    val Trash = Color(0xFFA8605E)
    val About = Color(0xFF4E8A8C)
    val Sponsor = Color(0xFF9A6070)
    val Bug = Color(0xFFA08A4E)
    val Privacy = Color(0xFF4E8A8C)
    val Shortcuts = Color(0xFF5A7CA0)
    val GoodToKnow = Color(0xFFB8892E)
}

/** The installed version, e.g. "V.1.4.5" (see [releaseVersion]). */
@Composable
private fun appVersionName(): String {
    val context = LocalPlatformContext.current
    return remember(context) { releaseVersion(context.platformAppVersionName()) }
}

/** The version people see: "V.2.1.1" for the test build "V.2.1.1-3" and for Apple's plain "2.1.1". */
internal fun releaseVersion(installed: String): String =
    Regex("""\d+(\.\d+)*""").find(installed)?.let { "V." + it.value } ?: installed

/** The app's mark, name and version at the top of the about page. */
@Composable
private fun AboutIdentityCard() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(SettingsGroupShape)
            .background(settingsControlColor())
            .padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        KgsAppLogo(
            // The mark fills about 62 % of this drawable; at 92 dp it matches the 56 dp mark in KGS Notes.
            modifier = Modifier.size(92.dp),
        )
        Text("KGS Calendar", color = WarmInk, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold)
        Text(stringResource(Res.string.version_value, appVersionName()), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp, lineHeight = 20.sp)
        Text(
            stringResource(Res.string.about_tagline),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 10.dp, start = 24.dp, end = 24.dp),
        )
    }
}
private const val GoogleCalendarSyncSelectUrl = "https://calendar.google.com/calendar/syncselect"

@Composable
private fun AndroidProviderDiagnosticsCard(
    hiddenCalendarNames: List<String>,
    showDisabledProviderCalendars: Boolean,
    onDisabledProviderCalendarsVisibleChanged: (Boolean) -> Unit,
) {
    val context = LocalPlatformContext.current
    var expanded by remember { mutableStateOf(false) }
    val collapsedCount = 3
    val shownNames = if (expanded) hiddenCalendarNames else hiddenCalendarNames.take(collapsedCount)
    val remaining = (hiddenCalendarNames.size - collapsedCount).coerceAtLeast(0)
    val cardColor = SyncPendingOrange.copy(alpha = if (MaterialTheme.colorScheme.background.isDark()) 0.26f else 0.14f)
    val textColor = WarmInk
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = SettingsControlShape,
        color = cardColor,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = SyncPendingOrange,
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    stringResource(Res.string.android_hidden_calendars_title),
                    color = textColor,
                    fontSize = 15.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    shownNames.forEach { name ->
                        Text(
                            "- $name",
                            color = textColor,
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                        )
                    }
                    if (!expanded && remaining > 0) {
                        Text(
                            stringResource(Res.string.more_hidden_calendars, remaining),
                            color = WarmBrown,
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { expanded = true }
                                .padding(vertical = 2.dp),
                        )
                    } else if (expanded && remaining > 0) {
                        TextButton(onClick = { expanded = false }) {
                            Text(stringResource(Res.string.show_less))
                        }
                    }
                }
            }
            explanation(Res.string.android_hidden_calendars_help)?.let { help ->
                Text(
                    help,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { context.openUrl(GoogleCalendarSyncSelectUrl) },
                    shape = SettingsControlShape,
                    modifier = Modifier.fillMaxWidth().height(SettingsControlHeight),
                ) {
                    Text(stringResource(Res.string.open_google_syncselect))
                }
                Button(
                    onClick = { onDisabledProviderCalendarsVisibleChanged(!showDisabledProviderCalendars) },
                    shape = SettingsControlShape,
                    colors = ButtonDefaults.buttonColors(containerColor = WarmBrown),
                    modifier = Modifier.fillMaxWidth().height(SettingsControlHeight),
                ) {
                    Text(
                        if (showDisabledProviderCalendars) {
                            stringResource(Res.string.hide_disabled_provider_calendars)
                        } else {
                            stringResource(Res.string.show_disabled_provider_calendars)
                        },
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun PrivacyTextRow(title: String, body: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(settingsControlColor())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, color = WarmInk, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
        SelectionContainer {
            Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
fun CollectionSettingsSheet(
    collection: CollectionEntity,
    visibleInViews: Boolean,
    onSave: (String, Int?) -> Unit,
    onEnabledChanged: (Boolean) -> Unit,
    onVisibleInViewsChanged: (Boolean) -> Unit,
    eventsVisible: Boolean = true,
    tasksVisible: Boolean = true,
    onEventsVisibleChanged: (Boolean) -> Unit = {},
    onTasksVisibleChanged: (Boolean) -> Unit = {},
    categoriesSynced: Boolean = true,
    onCategoriesSyncedChanged: (Boolean) -> Unit = {},
    onDelete: (() -> Unit)? = null,
    groupName: String? = null,
    onChooseGroup: (() -> Unit)? = null,
    onExport: (PlatformUri) -> Unit = {},
    onShareLink: (String) -> Unit = {},
    onClose: () -> Unit,
) {
    val publicUrl = remember(collection) { collection.publicCalendarUrl() }
    val exportLauncher = rememberCreateDocumentLauncher("text/calendar") { uri -> uri?.let(onExport) }
    var name by remember(collection.href) { mutableStateOf(collection.displayName) }
    var customColor by remember(collection.href) { mutableStateOf(collection.customColor) }
    var enabled by remember(collection.href) { mutableStateOf(collection.isEnabled) }
    var confirmDelete by remember(collection.href) { mutableStateOf(false) }
    var metadataExpanded by remember(collection.href) { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val metadataRows = collection.localizedPermissionMetadataRows()
    val automaticColor = collection.automaticColor ?: collection.sourceColor ?: collection.color
    val automaticDescription = if (collection.sourceColor != null) {
        explanation(Res.string.source_color_help)
    } else {
        explanation(Res.string.auto_color_help)
    }

    // The sheet is as light as the cards, so its groups take the page color to stand out.
    CompositionLocalProvider(LocalSettingsRowColor provides MaterialTheme.colorScheme.background) {
      // The top bar stays in place like the editor's; only the settings below it scroll.
      Column(Modifier.fillMaxSize()) {
        EditorTopBar(
            title = stringResource(Res.string.calendar),
            onClose = onClose,
            onSave = { onSave(name, customColor) },
            modifier = Modifier.padding(horizontal = 24.dp).sheetContentPart("bar"),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .fadingScroll(scrollState),
        ) {
          Column(
            modifier = Modifier
                .sheetContentPart("settings")
                .padding(start = 24.dp, end = 24.dp, top = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (collection.supportsEvents) CalendarCapabilityChip(stringResource(Res.string.events), Color(0xFF2F5AEA))
                if (collection.supportsTasks) CalendarCapabilityChip(stringResource(Res.string.tasks), Color(0xFF00A86B))
            }
            OutlinedTextField(
                name,
                { name = it },
                label = { Text(stringResource(Res.string.name)) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                // Filled where the sheet is a popup (the desktop): an outline alone is hard to see there.
                colors = if (LocalOnPopupSurface.current) dialogFieldColors() else OutlinedTextFieldDefaults.colors(),
                modifier = Modifier.fillMaxWidth(),
            )
            SettingsGroup(horizontalPadding = 0.dp) {
                SettingsColorRow(
                    title = stringResource(Res.string.color),
                    subtitle = if (customColor == null) automaticDescription else stringResource(Res.string.custom_color_active),
                    selectedColor = customColor,
                    automaticColor = automaticColor,
                    onColorSelected = { customColor = it },
                )
                if (groupName != null && onChooseGroup != null) {
                    SettingsNavRow(
                        title = stringResource(Res.string.calendar_group_choose),
                        subtitle = groupName,
                        icon = Icons.Default.Folder,
                        onClick = onChooseGroup,
                    )
                }
            }
            SettingsGroup(horizontalPadding = 0.dp) {
                SettingsSwitchRow(
                    title = appString(Res.string.calendar_show_in_views),
                    subtitle = appString(Res.string.calendar_hide_mutes_reminders),
                    checked = visibleInViews,
                    onCheckedChange = onVisibleInViewsChanged,
                    warningUnchecked = !visibleInViews,
                )
                // Calendars with both events and tasks can hide one of the two. Hiding both hides the calendar.
                if (collection.supportsEvents && collection.supportsTasks) {
                    SettingsReveal(visible = visibleInViews) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            SettingsSwitchRow(
                                title = appString(Res.string.calendar_show_events),
                                checked = eventsVisible,
                                onCheckedChange = onEventsVisibleChanged,
                                warningUnchecked = !eventsVisible,
                            )
                            SettingsSwitchRow(
                                title = appString(Res.string.calendar_show_tasks),
                                checked = tasksVisible,
                                onCheckedChange = onTasksVisibleChanged,
                                warningUnchecked = !tasksVisible,
                            )
                        }
                    }
                }
                // Device calendars have no categories.
                if (!collection.isAndroidProviderCollection()) {
                    SettingsSwitchRow(
                        title = stringResource(Res.string.calendar_use_categories),
                        subtitle = explanation(Res.string.calendar_use_categories_help),
                        checked = categoriesSynced,
                        onCheckedChange = onCategoriesSyncedChanged,
                    )
                }
                SettingsSwitchRow(
                    title = stringResource(Res.string.active),
                    subtitle = explanation(Res.string.calendar_active_help),
                    checked = enabled,
                    onCheckedChange = {
                        enabled = it
                        onEnabledChanged(it)
                    },
                )
            }
            SettingsGroup(horizontalPadding = 0.dp) {
                SettingsRow(
                    title = stringResource(Res.string.metadata),
                    onClick = { metadataExpanded = !metadataExpanded },
                ) {
                    Icon(
                        Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp).rotateWhen(metadataExpanded),
                    )
                }
                SettingsReveal(visible = metadataExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(settingsControlColor())
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        metadataRows.forEach { row ->
                            CalendarMetadataRow(label = row.first, value = row.second)
                        }
                    }
                }
            }
            publicUrl?.let { url ->
                SettingsGroup(horizontalPadding = 0.dp, footer = stringResource(Res.string.share_public_link_footer)) {
                    SettingsRow(
                        title = stringResource(Res.string.share_public_link),
                        leading = {
                            Icon(Icons.Default.Share, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                        },
                        onClick = { onShareLink(url) },
                    )
                }
            }
            SettingsGroup(horizontalPadding = 0.dp, footer = stringResource(Res.string.export_single_calendar_footer)) {
                SettingsRow(
                    title = stringResource(Res.string.export_calendar),
                    leading = {
                        Icon(Icons.Default.FileDownload, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                    },
                    onClick = { exportLauncher("${collection.displayName.exportFileName()}.ics") },
                )
            }
            if (onDelete != null) {
                TextButton(
                    onClick = { confirmDelete = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.delete_server_calendar), color = MaterialTheme.colorScheme.error, fontSize = 15.sp)
                }
            }
            Spacer(Modifier.height(18.dp))
          }
        }
      }
    }
    if (confirmDelete) {
        KgsAlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(Res.string.delete_server_calendar)) },
            text = { Text(stringResource(Res.string.delete_server_calendar_warning, collection.displayName)) },
            confirmButton = {
                DialogConfirmButton(
                    text = stringResource(Res.string.delete),
                    destructive = true,
                    onClick = {
                        confirmDelete = false
                        onDelete?.invoke()
                    },
                )
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
}

fun String?.toJsonObjectOrNull(): JSONObject? =
    takeIf { !it.isNullOrBlank() }?.let { json ->
        runCatching { JSONObject(json) }.getOrNull()
    }

fun JSONObject.optBooleanOrNull(name: String): Boolean? =
    if (has(name) && !isNull(name)) optBoolean(name) else null

fun JSONObject.optIntOrNull(name: String): Int? =
    if (has(name) && !isNull(name)) optInt(name) else null

fun JSONObject.optStringOrNull(name: String): String? =
    if (has(name) && !isNull(name)) optString(name) else null

fun CollectionEntity.eventEditorCapabilities(): EventEditorCapabilities =
    if (!isAndroidProviderCollection()) {
        EventEditorCapabilities.Full
    } else {
        EventEditorCapabilities(
            recurrence = true,
            reminders = capabilitiesJson.toJsonObjectOrNull()?.optBooleanOrNull("reminders") != false,
            location = true,
            notes = true,
            status = false,
            categories = false,
            color = true,
            participants = false,
        )
    }

fun CollectionEntity.isVisibleInSettingsCalendarList(): Boolean =
    !(href.isLocalCollectionHref() && !isEnabled)
