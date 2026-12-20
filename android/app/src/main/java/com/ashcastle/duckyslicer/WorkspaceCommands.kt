package com.ashcastle.duckyslicer

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import java.text.Normalizer
import java.util.Locale

internal enum class CommandGroup(val title: Int) {
    OPEN(R.string.commands_open), TOOL(R.string.commands_tools), EXPORT(R.string.commands_export)
}

internal data class WorkspaceCommand(
    val title: Int,
    val icon: ImageVector,
    val keywords: String,
    val group: CommandGroup = CommandGroup.TOOL,
    val enabled: Boolean = true,
    val run: () -> Unit,
)

private const val INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"

// On two-set Korean keyboards "nonplanar" can arrive as "ㅜㅐㅜㅔㅣ뭄ㄱ".
// Recover the keys only for multi-character queries, after normal matching.
private fun keyboardKeys(value: String): String = buildString {
    val consonants = "ㄱㄲㄳㄴㄵㄶㄷㄸㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅃㅄㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    val vowels = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
    val endings = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"
    for (c in Normalizer.normalize(value, Normalizer.Form.NFD)) {
        val key = when (c) {
            in 'ᄀ'..'ᄒ' -> INITIALS[c - 'ᄀ']
            in 'ᅡ'..'ᅵ' -> vowels[c - 'ᅡ']
            in 'ᆨ'..'ᇂ' -> endings[c - 'ᆨ' + 1]
            else -> c
        }
        when (key) {
            in consonants -> append(consonantKeys[consonants.indexOf(key)])
            in vowels -> append(vowelKeys[vowels.indexOf(key)])
            else -> append(key)
        }
    }
}

private val consonantKeys = "r r rt s sw sg e e f fr fa fq ft fx fv fg a q q qt t t d w w c z x v g".split(' ')
private val vowelKeys = "k o i o j p u p h hk ho hl y n nj np nl b m ml l".split(' ')

internal fun matchesWorkspaceCommand(label: String, keywords: String, query: String): Boolean {
    if (query.isBlank()) return true
    fun compact(text: String) = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFC)
        .filter { it.isLetterOrDigit() }
    val source = compact("$label $keywords")
    val initials = buildString {
        for (c in source) if (c in '가'..'힣') append(INITIALS[(c - '가') / 588])
    }
    return query.trim().split(' ', '\t').all { word ->
        val term = compact(word)
        term in source || (term.all { it in INITIALS } && term in initials) ||
            (term.length >= 3 && keyboardKeys(term) in keyboardKeys(source))
    }
}

@Composable
internal fun WorkspaceCommands(
    actions: List<WorkspaceCommand>,
    ongoing: List<WorkspaceCommand>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val prefs = remember(context) {
        context.applicationContext.getSharedPreferences("workspace-command-pins", Context.MODE_PRIVATE)
    }
    val knownNames = actions.associateWith { resources.getResourceEntryName(it.title) }
    var pins by remember(prefs) {
        mutableStateOf(prefs.getString("items", "").orEmpty().split(',').filter { it.isNotBlank() }.distinct().take(4))
    }
    val pinned = pins.mapNotNull { key -> actions.firstOrNull { knownNames[it] == key } }
    var editing by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf(CommandGroup.OPEN) }
    var cleared by rememberSaveable { mutableStateOf("") }
    fun persist(items: List<String>) {
        pins = items
        prefs.edit().putString("items", items.joinToString(",")).apply()
    }
    val sections = CommandGroup.entries.filter { section -> actions.any { it.group == section } }
    val active = group.takeIf { it in sections } ?: CommandGroup.OPEN
    AssistSheet(
        title = stringResource(R.string.commands_title), onDismiss = onDismiss,
        headingAction = {
            TextButton(onClick = { cleared = ""; editing = !editing }) {
                Icon(if (editing) Icons.Filled.PushPin else Icons.Outlined.PushPin, null, Modifier.size(17.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(if (editing) R.string.commands_done else R.string.commands_edit))
            }
        },
    ) {
        val focus = LocalFocusManager.current
        @Composable
        fun entry(command: WorkspaceCommand, canPin: Boolean = true) {
            val name = stringResource(command.title)
            val key = knownNames[command]
            val chosen = key in pins
            val toggle = editing && canPin && key != null
            val enabled = if (toggle) chosen || pins.size < 4 else command.enabled
            val hint = if (toggle) stringResource(
                if (chosen) R.string.commands_pinned else R.string.commands_pin, name,
            ) else null
            val color = when {
                !enabled -> DuckyPalette.textMuted.copy(alpha = 0.55f)
                !canPin -> DuckyPalette.warning
                chosen && toggle -> DuckyPalette.accent
                else -> DuckyPalette.text
            }
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
                    .clickable(enabled = enabled, role = Role.Button, onClickLabel = hint) {
                        if (toggle) {
                            cleared = ""
                            persist(if (chosen) pins - key else (pins + key).take(4))
                        } else {
                            focus.clearFocus()
                            onDismiss()
                            command.run()
                        }
                    }.heightIn(min = 50.dp).padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(13.dp),
            ) {
                Icon(command.icon, null, Modifier.size(21.dp),
                    tint = if (!canPin || !enabled) color else DuckyPalette.accent)
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium, color = color)
                if (toggle) Icon(
                    if (chosen) Icons.Filled.PushPin else Icons.Outlined.PushPin, null, Modifier.size(18.dp),
                    tint = if (chosen) DuckyPalette.accent else DuckyPalette.textMuted,
                )
            }
        }
        if (ongoing.isNotEmpty()) {
            Column { ongoing.forEach { entry(it, false) } }
        }
        OutlinedTextField(
            query, { query = it.take(72) }, Modifier.fillMaxWidth(), singleLine = true,
            shape = RoundedCornerShape(22.dp),
            placeholder = { Text(stringResource(R.string.commands_search)) },
            leadingIcon = { Icon(Icons.Default.Search, stringResource(R.string.commands_search)) },
            trailingIcon = if (query.isNotEmpty()) ({
                IconButton(onClick = { query = "" }) {
                    Icon(Icons.Default.Close, stringResource(R.string.commands_clear))
                }
            }) else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        )
        if (editing) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.commands_pin_note), Modifier.weight(1f), color = DuckyPalette.textMuted,
                    style = MaterialTheme.typography.bodySmall)
                if (pins.isNotEmpty()) TextButton(onClick = {
                    cleared = pins.joinToString(",")
                    persist(emptyList())
                }) { Text(stringResource(R.string.commands_clear_pins)) }
                else if (cleared.isNotEmpty()) TextButton(onClick = {
                    persist(cleared.split(','))
                    cleared = ""
                }) { Text(stringResource(R.string.undo)) }
            }
        }
        if (query.isNotBlank()) {
            val matches = actions.filter { matchesWorkspaceCommand(resources.getString(it.title), it.keywords, query) }
            if (matches.isEmpty()) AssistNote(stringResource(R.string.commands_nothing))
            else Column { matches.forEach { entry(it) } }
        } else {
            if (pinned.isNotEmpty() && !editing) {
                AssistTitle(stringResource(R.string.commands_favorites))
                Column { pinned.forEach { entry(it) } }
            }
            AssistChoices(sections.map { stringResource(it.title) }, sections.indexOf(active)) { group = sections[it] }
            Column {
                actions.filter { it.group == active && (editing || it !in pinned) }.forEach { entry(it) }
            }
        }
    }
}
