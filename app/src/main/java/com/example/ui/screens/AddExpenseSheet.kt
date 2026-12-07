package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.GroupMemberEntity
import com.example.data.repository.ExpenseWithDetails
import com.example.domain.engine.ComputedShare
import com.example.domain.engine.SplitCalculator
import com.example.domain.engine.SplitValidationResult
import com.example.domain.model.CurrencyFormatter
import com.example.domain.model.ExpenseCategory
import com.example.domain.model.SplitType
import com.example.ui.components.AmountText
import com.example.ui.components.MemberAvatar
import com.example.ui.components.expenseCategoryIcon
import com.example.ui.theme.LocalOndaColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddExpenseSheet(
    currencyCode: String,
    members: List<GroupMemberEntity>,
    defaultPayerId: String,
    editingExpense: ExpenseWithDetails?,
    onDismiss: () -> Unit,
    onSave: (
        existingId: String?,
        title: String,
        category: ExpenseCategory,
        totalAmountMinor: Long,
        notes: String,
        splitType: SplitType,
        payers: List<Pair<String, Long>>,
        shares: List<ComputedShare>
    ) -> Unit
) {
    val ondaColors = LocalOndaColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val currencySpec = CurrencyFormatter.specFor(currencyCode)

    var title by remember { mutableStateOf(editingExpense?.expense?.title.orEmpty()) }
    var amountText by remember {
        mutableStateOf(
            editingExpense?.let {
                CurrencyFormatter.minorToEditableString(it.expense.totalAmountMinor, currencyCode)
            }.orEmpty()
        )
    }
    var category by remember {
        mutableStateOf(
            editingExpense?.expense?.category?.let { raw ->
                ExpenseCategory.entries.firstOrNull { it.name == raw }
            } ?: ExpenseCategory.FOOD
        )
    }
    var notes by remember { mutableStateOf(editingExpense?.expense?.notes.orEmpty()) }
    var splitType by remember {
        mutableStateOf(
            editingExpense?.expense?.splitType?.let { raw ->
                SplitType.entries.firstOrNull { it.name == raw }
            } ?: SplitType.EQUAL
        )
    }

    // Payer state
    val initialPayers = editingExpense?.payers.orEmpty()
    var isMultiPayer by remember { mutableStateOf(initialPayers.size > 1) }
    var singlePayerId by remember {
        mutableStateOf(
            initialPayers.firstOrNull()?.memberId
                ?: members.firstOrNull { it.id == defaultPayerId }?.id
                ?: members.firstOrNull()?.id.orEmpty()
        )
    }
    val multiPayerInputs = remember {
        mutableStateMapOf<String, String>().apply {
            initialPayers.forEach { p ->
                put(p.memberId, CurrencyFormatter.minorToEditableString(p.paidAmountMinor, currencyCode))
            }
        }
    }

    // Participant selection & custom inputs
    val selectedParticipants = remember {
        mutableStateMapOf<String, Boolean>().apply {
            val editIds = editingExpense?.shares?.map { it.memberId }?.toSet()
            members.forEach { m ->
                put(m.id, editIds == null || m.id in editIds)
            }
        }
    }
    val exactInputs = remember {
        mutableStateMapOf<String, String>().apply {
            editingExpense?.shares?.forEach { s ->
                if (editingExpense.expense.splitType == SplitType.EXACT.name) {
                    put(s.memberId, CurrencyFormatter.minorToEditableString(s.owedAmountMinor, currencyCode))
                }
            }
        }
    }
    val percentInputs = remember {
        mutableStateMapOf<String, String>().apply {
            editingExpense?.shares?.forEach { s ->
                if (editingExpense.expense.splitType == SplitType.PERCENT.name) {
                    put(s.memberId, s.inputValue.toString())
                }
            }
        }
    }
    val shareWeightInputs = remember {
        mutableStateMapOf<String, String>().apply {
            members.forEach { m -> put(m.id, "1") }
            editingExpense?.shares?.forEach { s ->
                if (editingExpense.expense.splitType == SplitType.SHARES.name) {
                    put(s.memberId, s.inputValue.toInt().coerceAtLeast(1).toString())
                }
            }
        }
    }

    val parsedAmountMinor = CurrencyFormatter.parseToMinorUnits(amountText, currencyCode) ?: 0L
    val activeParticipantIds = members.filter { selectedParticipants[it.id] == true }.map { it.id }

    val splitResult = remember(
        parsedAmountMinor,
        splitType,
        activeParticipantIds,
        exactInputs.toMap(),
        percentInputs.toMap(),
        shareWeightInputs.toMap()
    ) {
        SplitCalculator.calculate(
            totalAmountMinor = parsedAmountMinor,
            splitType = splitType,
            participantIds = activeParticipantIds,
            exactAmountsMinor = exactInputs.mapValues {
                CurrencyFormatter.parseToMinorUnits(it.value, currencyCode) ?: 0L
            },
            percentages = percentInputs.mapValues { it.value.toDoubleOrNull() ?: 0.0 },
            shareWeights = shareWeightInputs.mapValues { it.value.toDoubleOrNull() ?: 0.0 }
        )
    }

    val computedPayers: List<Pair<String, Long>> = if (!isMultiPayer) {
        if (singlePayerId.isNotBlank() && parsedAmountMinor > 0L) listOf(singlePayerId to parsedAmountMinor) else emptyList()
    } else {
        members.mapNotNull { m ->
            val v = CurrencyFormatter.parseToMinorUnits(multiPayerInputs[m.id].orEmpty(), currencyCode) ?: 0L
            if (v > 0L) m.id to v else null
        }
    }
    val payerSumMinor = computedPayers.sumOf { it.second }
    val payersValid = parsedAmountMinor > 0L && payerSumMinor == parsedAmountMinor && computedPayers.isNotEmpty()
    val canSave = title.trim().isNotEmpty() && payersValid && splitResult is SplitValidationResult.Valid

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = if (editingExpense == null) "Add a bill" else "Edit bill",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("What was it for?") },
                placeholder = { Text("e.g. Highway Dhaba, Airport Cab, Chai") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("expense_title_input")
            )

            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Total amount (${currencySpec.symbol.trim()})") },
                prefix = {
                    Text(
                        text = currencySpec.symbol,
                        style = MaterialTheme.typography.titleLarge,
                        color = ondaColors.brandTerracotta
                    )
                },
                placeholder = { Text("0") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("expense_amount_input")
            )

            // Categories
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ExpenseCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = category == cat,
                        onClick = { category = cat },
                        leadingIcon = {
                            Icon(
                                imageVector = expenseCategoryIcon(cat.name),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(cat.label) }
                    )
                }
            }

            // Who paid?
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Paid by",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (members.size > 1) {
                        TextButton(onClick = { isMultiPayer = !isMultiPayer }) {
                            Text(if (isMultiPayer) "Single payer" else "Multiple payers")
                        }
                    }
                }

                if (!isMultiPayer) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        members.forEach { m ->
                            FilterChip(
                                selected = singlePayerId == m.id,
                                onClick = { singlePayerId = m.id },
                                label = { Text(m.displayName) }
                            )
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        members.forEach { m ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                MemberAvatar(name = m.displayName, colorIndex = m.avatarColorIndex, size = 32.dp)
                                Text(
                                    text = m.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = multiPayerInputs[m.id].orEmpty(),
                                    onValueChange = { multiPayerInputs[m.id] = it },
                                    prefix = { Text(currencySpec.symbol) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.width(120.dp)
                                )
                            }
                        }
                        if (parsedAmountMinor > 0L && payerSumMinor != parsedAmountMinor) {
                            val diff = parsedAmountMinor - payerSumMinor
                            Text(
                                text = if (diff > 0L) "Add ${CurrencyFormatter.format(diff, currencyCode)} more to match total"
                                else "Over total by ${CurrencyFormatter.format(-diff, currencyCode)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = ondaColors.debtCoral
                            )
                        }
                    }
                }
            }

            // How to split?
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Split between",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SplitType.entries.forEach { st ->
                        val label = if (st == SplitType.EXACT) "Exact ${currencySpec.symbol.trim()}" else st.label
                        FilterChip(
                            selected = splitType == st,
                            onClick = { splitType = st },
                            label = { Text(label) },
                            modifier = Modifier.testTag("split_type_${st.name.lowercase()}")
                        )
                    }
                }

                val computedByMember = (splitResult as? SplitValidationResult.Valid)
                    ?.shares?.associateBy { it.memberId }.orEmpty()

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, ondaColors.subtleBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        members.forEach { m ->
                            val isChecked = selectedParticipants[m.id] == true
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { selectedParticipants[m.id] = it }
                                )
                                MemberAvatar(name = m.displayName, colorIndex = m.avatarColorIndex, size = 30.dp)
                                Text(
                                    text = m.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                when (splitType) {
                                    SplitType.EQUAL -> {
                                        val shareAmt = computedByMember[m.id]?.owedMinor ?: 0L
                                        AmountText(
                                            text = if (isChecked && parsedAmountMinor > 0L) {
                                                CurrencyFormatter.format(shareAmt, currencyCode)
                                            } else "—",
                                            fontSize = 15.sp,
                                            color = if (isChecked) MaterialTheme.colorScheme.onSurface
                                            else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    SplitType.EXACT -> {
                                        OutlinedTextField(
                                            value = exactInputs[m.id].orEmpty(),
                                            onValueChange = {
                                                exactInputs[m.id] = it
                                                if (it.isNotBlank()) selectedParticipants[m.id] = true
                                            },
                                            prefix = { Text(currencySpec.symbol) },
                                            singleLine = true,
                                            shape = RoundedCornerShape(12.dp),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.width(116.dp)
                                        )
                                    }
                                    SplitType.PERCENT -> {
                                        OutlinedTextField(
                                            value = percentInputs[m.id].orEmpty(),
                                            onValueChange = {
                                                percentInputs[m.id] = it
                                                if (it.isNotBlank()) selectedParticipants[m.id] = true
                                            },
                                            suffix = { Text("%") },
                                            singleLine = true,
                                            shape = RoundedCornerShape(12.dp),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.width(100.dp)
                                        )
                                    }
                                    SplitType.SHARES -> {
                                        OutlinedTextField(
                                            value = shareWeightInputs[m.id].orEmpty(),
                                            onValueChange = {
                                                shareWeightInputs[m.id] = it
                                                if (it.isNotBlank()) selectedParticipants[m.id] = true
                                            },
                                            suffix = { Text("x") },
                                            singleLine = true,
                                            shape = RoundedCornerShape(12.dp),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            modifier = Modifier.width(88.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (parsedAmountMinor > 0L && splitResult is SplitValidationResult.Invalid) {
                    val hint = if (splitType == SplitType.EXACT && splitResult.remainingMinor != 0L) {
                        val rem = splitResult.remainingMinor
                        if (rem > 0L) "Remaining to assign: ${CurrencyFormatter.format(rem, currencyCode)}"
                        else "Over total by ${CurrencyFormatter.format(-rem, currencyCode)}"
                    } else splitResult.message

                    Text(
                        text = hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = ondaColors.debtCoral,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Note (optional)") },
                placeholder = { Text("e.g. Paid via GPay at petrol pump") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    val valid = splitResult as? SplitValidationResult.Valid ?: return@Button
                    onSave(
                        editingExpense?.expense?.id,
                        title.trim(),
                        category,
                        parsedAmountMinor,
                        notes.trim(),
                        splitType,
                        computedPayers,
                        valid.shares
                    )
                },
                enabled = canSave,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("expense_save_button")
            ) {
                Text(if (editingExpense == null) "Save Bill" else "Update Bill")
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
