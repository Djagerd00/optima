package com.optima.optimizer.ui.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.optima.optimizer.R
import com.optima.optimizer.di.AppContainer
import com.optima.optimizer.domain.model.AssistantTopic
import com.optima.optimizer.domain.model.DiagnosticsInput
import com.optima.optimizer.domain.model.Insight
import com.optima.optimizer.domain.model.Severity
import com.optima.optimizer.ui.common.InsightCard
import com.optima.optimizer.ui.common.bytes
import com.optima.optimizer.ui.common.formatDecimal
import com.optima.optimizer.ui.common.formatTemp
import com.optima.optimizer.ui.common.optimaViewModel
import com.optima.optimizer.ui.common.percent
import com.optima.optimizer.ui.components.DetailScaffold
import com.optima.optimizer.ui.components.IconBadge
import com.optima.optimizer.ui.components.LoadingBox
import com.optima.optimizer.ui.components.OptimaChip
import com.optima.optimizer.ui.dashboard.thermalStatusLabel
import com.optima.optimizer.ui.navigation.LocalNavigator
import com.optima.optimizer.ui.theme.OptimaColors
import com.optima.optimizer.ui.theme.OptimaIcons
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

sealed interface ChatMessage {
    val id: Long

    data class User(override val id: Long, val text: String) : ChatMessage
    data class Greeting(override val id: Long, val input: DiagnosticsInput, val insights: List<Insight>) : ChatMessage
    data class Answer(override val id: Long, val topic: AssistantTopic, val input: DiagnosticsInput, val insights: List<Insight>) : ChatMessage
    data class NotUnderstood(override val id: Long) : ChatMessage
}

data class AssistantState(val messages: List<ChatMessage> = emptyList(), val thinking: Boolean = true)

class AssistantViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(AssistantState())
    val state: StateFlow<AssistantState> = _state.asStateFlow()
    private var nextId = 0L

    init {
        viewModelScope.launch {
            val input = c.diagnostics(c.deviceRepository.snapshot(), deep = true)
            val insights = c.insightEngine.build(input)
            _state.update { it.copy(thinking = false, messages = it.messages + ChatMessage.Greeting(nextId++, input, insights)) }
        }
    }

    fun ask(topic: AssistantTopic, question: String) {
        _state.update { it.copy(thinking = true, messages = it.messages + ChatMessage.User(nextId++, question)) }
        viewModelScope.launch {
            // Fresh measurements for every answer.
            val input = c.diagnostics(c.deviceRepository.snapshot(), deep = topic == AssistantTopic.SECURITY)
            val insights = c.insightEngine.forTopic(c.insightEngine.build(input), topic)
            _state.update { it.copy(thinking = false, messages = it.messages + ChatMessage.Answer(nextId++, topic, input, insights)) }
        }
    }

    fun askFree(text: String) {
        val q = text.trim()
        if (q.isEmpty()) return
        val topic = c.insightEngine.classify(q)
        if (topic != null) {
            ask(topic, q)
        } else {
            _state.update { it.copy(messages = it.messages + ChatMessage.User(nextId++, q) + ChatMessage.NotUnderstood(nextId++)) }
        }
    }
}

private fun topicLabel(t: AssistantTopic): Int = when (t) {
    AssistantTopic.PLAN -> R.string.q_plan
    AssistantTopic.STORAGE -> R.string.q_storage
    AssistantTopic.HEAT -> R.string.q_heat
    AssistantTopic.BATTERY -> R.string.q_battery
    AssistantTopic.SLOW -> R.string.q_slow
    AssistantTopic.SECURITY -> R.string.q_security
}

@Composable
fun AssistantScreen() {
    val vm = optimaViewModel { AssistantViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val listState = rememberLazyListState()
    var text by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(state.messages.size, state.thinking) {
        val count = listState.layoutInfo.totalItemsCount
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    DetailScaffold(
        title = stringResource(R.string.assistant_title),
        onBack = navigator::back,
        bottomBar = {
            Column(
                Modifier
                    .background(OptimaColors.Background)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                val topics = AssistantTopic.entries.toList()
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
                    items(topics) { t ->
                        val label = stringResource(topicLabel(t))
                        OptimaChip(label, selected = false, onClick = { vm.ask(t, label) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text(stringResource(R.string.assistant_hint)) },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            vm.askFree(text)
                            text = ""
                        }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OptimaColors.Accent,
                            unfocusedBorderColor = OptimaColors.Stroke,
                            focusedContainerColor = OptimaColors.Card,
                            unfocusedContainerColor = OptimaColors.Card,
                            cursorColor = OptimaColors.Accent,
                        ),
                    )
                    IconButton(onClick = {
                        vm.askFree(text)
                        text = ""
                    }) {
                        Icon(OptimaIcons.Send, stringResource(R.string.action_send), tint = OptimaColors.Accent)
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 12.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "disclaimer") {
                Text(stringResource(R.string.assistant_disclaimer), style = MaterialTheme.typography.bodySmall, color = OptimaColors.TextTertiary)
            }
            items(state.messages, key = { it.id }) { message ->
                when (message) {
                    is ChatMessage.User -> UserBubble(message.text)
                    is ChatMessage.Greeting -> AssistantBubble {
                        GreetingText(message.input, message.insights)
                        message.insights.filter { it.severity != Severity.GOOD }.take(3).forEachIndexed { i, ins ->
                            InsightCard(ins, Modifier.padding(top = 8.dp), numbered = i + 1)
                        }
                    }
                    is ChatMessage.Answer -> AssistantBubble {
                        TopicIntro(message.topic, message.input)
                        if (message.insights.isEmpty()) {
                            Text(stringResource(R.string.assistant_topic_ok), style = MaterialTheme.typography.bodyMedium, color = OptimaColors.Accent2, modifier = Modifier.padding(top = 6.dp))
                        }
                        message.insights.forEachIndexed { i, ins ->
                            InsightCard(
                                ins, Modifier.padding(top = 8.dp),
                                initiallyExpanded = message.topic != AssistantTopic.PLAN && i == 0,
                                numbered = if (message.topic == AssistantTopic.PLAN) i + 1 else null,
                            )
                        }
                    }
                    is ChatMessage.NotUnderstood -> AssistantBubble {
                        Text(stringResource(R.string.assistant_not_understood), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (state.thinking) {
                item(key = "thinking") { LoadingBox(stringResource(R.string.assistant_thinking)) }
            }
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = OptimaColors.Background,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp))
                .background(OptimaColors.Accent)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun AssistantBubble(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        IconBadge(OptimaIcons.Assistant, OptimaColors.Accent2, 32.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun GreetingText(input: DiagnosticsInput, insights: List<Insight>) {
    val problems = insights.count { it.severity == Severity.CRITICAL || it.severity == Severity.WARNING }
    val score = input.health?.total
    Text(
        if (score != null) stringResource(R.string.assistant_greeting, score, problems) else stringResource(R.string.assistant_greeting_no_data),
        style = MaterialTheme.typography.bodyLarge,
    )
}

@Composable
private fun TopicIntro(topic: AssistantTopic, input: DiagnosticsInput) {
    val s = input.snapshot
    val text = when (topic) {
        AssistantTopic.STORAGE -> if (s != null) {
            val base = stringResource(R.string.intro_storage, bytes(s.storage.freeBytes), bytes(s.storage.totalBytes), (s.storage.freeFraction * 100).roundToInt())
            val scan = input.lastScan
            if (scan != null) base + " " + stringResource(R.string.intro_storage_scan, bytes(scan.reclaimableBytes)) else base
        } else stringResource(R.string.assistant_greeting_no_data)
        AssistantTopic.HEAT -> if (s != null) {
            stringResource(R.string.intro_heat, formatTemp(s.thermal.batteryTempC ?: s.battery.temperatureC), thermalStatusLabel(s.thermal.status))
        } else stringResource(R.string.assistant_greeting_no_data)
        AssistantTopic.BATTERY -> if (s != null) {
            val rate = input.batteryStats?.avgDischargeRate
            val base = stringResource(R.string.intro_battery, s.battery.levelPercent, formatTemp(s.battery.temperatureC))
            if (rate != null) base + " " + stringResource(R.string.intro_battery_rate, formatDecimal(rate)) else base + " " + stringResource(R.string.intro_battery_no_history)
        } else stringResource(R.string.assistant_greeting_no_data)
        AssistantTopic.SLOW -> if (s != null) {
            stringResource(
                R.string.intro_slow,
                percent(s.memory.usedFraction),
                percent(s.storage.freeFraction),
                s.cpu.frequencyLoad?.let { percent(it) } ?: "—",
            )
        } else stringResource(R.string.assistant_greeting_no_data)
        AssistantTopic.SECURITY -> {
            val p = input.privacy
            if (p != null) stringResource(R.string.intro_security, p.highRiskApps, p.failedChecks.size) else stringResource(R.string.intro_security_none)
        }
        AssistantTopic.PLAN -> stringResource(R.string.intro_plan)
    }
    Text(text, style = MaterialTheme.typography.bodyLarge)
}
