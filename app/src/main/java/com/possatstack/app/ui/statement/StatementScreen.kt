package com.possatstack.app.ui.statement

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.possatstack.app.R
import com.possatstack.app.statement.EntryType
import com.possatstack.app.statement.Statement
import com.possatstack.app.statement.StatementEntry
import com.possatstack.app.statement.StatementPeriod
import com.possatstack.app.ui.components.InfoBanner
import com.possatstack.app.ui.components.KeyValueRow
import com.possatstack.app.ui.components.PosCard
import com.possatstack.app.ui.components.SectionTitle
import com.possatstack.app.ui.components.StatusTag
import com.possatstack.app.ui.components.TagTone
import com.possatstack.app.ui.components.dollarText
import com.possatstack.app.ui.components.satsText
import com.possatstack.app.ui.theme.BitcoinOrange
import com.possatstack.app.ui.theme.PosInk
import com.possatstack.app.ui.theme.PosLine
import com.possatstack.app.ui.theme.PosMuted
import com.possatstack.app.ui.theme.PosSuccess
import com.possatstack.app.util.PosDateFormat
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.history.BalanceChange
import com.possatstack.app.wallet.history.MovementAmount
import java.time.LocalDate
import kotlin.math.absoluteValue

@Composable
fun StatementScreen(
    onOpen: (StatementEntry) -> Unit,
    viewModel: StatementViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    val statement = state.statement
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
    ) {
        if (state.isUnavailable) {
            item { Banner(stringResource(R.string.statement_unavailable)) }
        }
        item { Options(StatementPeriod.entries, state.period, { it.label() }, viewModel::choosePeriod) }
        if (statement != null) item { Summary(statement) }
        statement?.unexplained?.let { difference ->
            item { Banner(stringResource(R.string.statement_unexplained, differenceText(difference))) }
        }
        item { Options(StatementFilter.entries, state.filter, { it.label() }, viewModel::chooseFilter) }
        if (statement == null) {
            if (!state.isUnavailable) item { Message(stringResource(R.string.statement_loading)) }
        } else {
            entries(state, onOpen)
        }
    }
}

private fun LazyListScope.entries(
    state: StatementViewModel.State,
    onOpen: (StatementEntry) -> Unit,
) {
    val waiting = state.waiting
    val settled = state.settled
    if (waiting.isEmpty() && settled.isEmpty()) {
        item { Message(stringResource(R.string.statement_empty)) }
        return
    }
    if (waiting.isNotEmpty()) {
        item { SectionTitle(stringResource(R.string.statement_waiting)) }
        rows(waiting, isDated = true, onOpen)
    }
    settled.groupBy { PosDateFormat.day(it.atEpochMs) }.forEach { (day, entries) ->
        item(key = "day-$day") { SectionTitle(dayText(day)) }
        rows(entries, isDated = false, onOpen)
    }
}

private fun LazyListScope.rows(
    entries: List<StatementEntry>,
    isDated: Boolean,
    onOpen: (StatementEntry) -> Unit,
) {
    items(entries, key = { it.id }) { entry ->
        EntryRow(entry, isDated, onClick = { onOpen(entry) })
        HorizontalDivider(color = PosLine)
    }
}

@Composable
private fun <T> Options(
    options: List<T>,
    selected: T,
    label: (T) -> Int,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(text = stringResource(label(option)), fontSize = 14.sp, maxLines = 1) },
                colors =
                    FilterChipDefaults.filterChipColors(
                        selectedContainerColor = BitcoinOrange.copy(alpha = 0.16f),
                        selectedLabelColor = PosInk,
                    ),
            )
        }
    }
}

@Composable
private fun Summary(statement: Statement) {
    PosCard(modifier = Modifier.padding(vertical = 8.dp)) {
        KeyValueRow(stringResource(R.string.statement_balance), balanceText(statement.balance))
        HorizontalDivider(color = PosLine)
        KeyValueRow(stringResource(R.string.statement_received), totalText(statement.received))
        KeyValueRow(stringResource(R.string.statement_sent), totalText(statement.sent))
        KeyValueRow(stringResource(R.string.statement_costs), totalText(statement.costs))
    }
}

@Composable
private fun EntryRow(
    entry: StatementEntry,
    isDated: Boolean,
    onClick: () -> Unit,
) {
    val at = if (isDated) PosDateFormat.dateTime(entry.atEpochMs) else PosDateFormat.time(entry.atEpochMs)
    val isGain = entry.isIncoming && (entry.type == EntryType.SALE || entry.type == EntryType.RECEIPT)
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(entry.title()),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = PosInk,
            )
            Text(
                text = listOfNotNull(at, entry.note()).joinToString(" · "),
                fontSize = 13.sp,
                color = PosMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            entry.status.label()?.let { StatusTag(stringResource(it), TagTone.WARNING) }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = entry.mainAmount(),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isGain) PosSuccess else PosInk,
            )
            entry.secondAmount()?.let { Text(text = it, fontSize = 13.sp, color = PosMuted) }
        }
    }
}

@Composable
private fun Banner(text: String) {
    InfoBanner(text = text, isWarning = true, modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
private fun Message(text: String) {
    Text(
        text = text,
        fontSize = 15.sp,
        color = PosMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
    )
}

@Composable
private fun dayText(day: LocalDate): String =
    when (day) {
        LocalDate.now() -> stringResource(R.string.today)
        LocalDate.now().minusDays(1) -> stringResource(R.string.statement_yesterday)
        else -> PosDateFormat.date(day)
    }

@Composable
private fun balanceText(balance: BalanceChange): String {
    val sats = satsText(balance.sats)
    return when {
        balance.dollars == DollarAmount.ZERO -> sats
        balance.sats == 0L -> dollarText(balance.dollars)
        else -> "${dollarText(balance.dollars)} + $sats"
    }
}

@Composable
private fun differenceText(difference: BalanceChange): String {
    val dollars = DollarAmount(difference.dollars.micros.absoluteValue).takeIf { it > DollarAmount.ZERO }
    val sats = difference.sats.absoluteValue.takeIf { it > 0 }
    return listOfNotNull(
        dollars?.let { amountText(MovementAmount.Dollar(it)) },
        sats?.let { satsText(it) },
    ).joinToString(" + ")
}
