package com.example.ui.controller

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.print.PrintAttributes
import android.print.PrintManager
import android.util.Base64
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.MedicineEntry
import com.example.data.model.PrescriptionFormatter
import com.example.data.model.PrescriptionItem
import com.example.data.model.PrescriptionPresets
import com.example.ui.theme.ClinicalBorder
import com.example.ui.theme.ClinicalSurface
import com.example.ui.theme.ClinicalSurfaceAlt
import com.example.ui.theme.CrimsonNoShow
import com.example.ui.theme.DeepIndigo
import com.example.ui.theme.EmeraldDark
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.InkDark
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.RoyalBlue
import com.example.ui.theme.RoyalBlueSoft
import com.example.ui.theme.SlateBody
import com.example.ui.theme.SlateMuted
import com.example.ui.viewmodel.ClinicQueueUiState
import java.io.ByteArrayOutputStream

@Composable
fun PrescriptionTabContent(
    state: ClinicQueueUiState,
    autoFillTokenKey: Long = 0L,
    onSavePrescription: (PrescriptionItem, (PrescriptionItem) -> Unit) -> Unit,
    onDeletePrescription: (Long) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val logoDataUrl = remember(context) { loadBrandLogoDataUrl(context) }

    var editingRxId by remember { mutableStateOf(0L) }
    var linkedTokenId by remember { mutableStateOf(0L) }
    var linkedTokenNumber by remember { mutableStateOf(0) }
    var doctorName by remember { mutableStateOf(state.activeDesk.name) }
    var patientName by remember { mutableStateOf("") }
    var patientAgeGender by remember { mutableStateOf("") }
    var vitals by remember { mutableStateOf("") }
    var diagnosis by remember { mutableStateOf("") }
    var advisoryNotes by remember { mutableStateOf("") }
    var labTests by remember { mutableStateOf("") }
    var followUpDate by remember { mutableStateOf("") }

    var medName by remember { mutableStateOf("") }
    var medDosage by remember { mutableStateOf("") }
    var medFrequency by remember { mutableStateOf("1-0-1") }
    var medDuration by remember { mutableStateOf("5 Days") }
    var medInstruction by remember { mutableStateOf(PrescriptionPresets.instructions.first()) }
    val medicines = remember { mutableStateListOf<MedicineEntry>() }

    var searchQuery by remember { mutableStateOf("") }
    var deleteCandidate by remember { mutableStateOf<PrescriptionItem?>(null) }

    fun loadFromServing() {
        val serving = state.currentServing ?: return
        editingRxId = 0L
        linkedTokenId = serving.id
        linkedTokenNumber = serving.tokenNumber
        doctorName = serving.deskName.ifBlank { state.activeDesk.name }
        patientName = serving.patientName.ifBlank { "Token #${serving.tokenNumber} Patient" }
        patientAgeGender = serving.patientAgeGenderSummary
        onShowMessage("Loaded Token #${serving.tokenNumber} into Prescription")
    }

    fun clearForm() {
        editingRxId = 0L
        linkedTokenId = 0L
        linkedTokenNumber = 0
        doctorName = state.activeDesk.name
        patientName = ""
        patientAgeGender = ""
        vitals = ""
        diagnosis = ""
        advisoryNotes = ""
        labTests = ""
        followUpDate = ""
        medName = ""
        medDosage = ""
        medFrequency = "1-0-1"
        medDuration = "5 Days"
        medInstruction = PrescriptionPresets.instructions.first()
        medicines.clear()
    }

    fun loadPrescriptionForEdit(rx: PrescriptionItem) {
        editingRxId = rx.id
        linkedTokenId = rx.tokenId
        linkedTokenNumber = rx.tokenNumber
        doctorName = rx.doctorName.ifBlank { state.activeDesk.name }
        patientName = rx.patientName
        patientAgeGender = rx.patientAgeGender
        vitals = rx.vitals
        diagnosis = rx.diagnosis
        advisoryNotes = rx.advisoryNotes
        labTests = rx.labTests
        followUpDate = rx.followUpDate
        medicines.clear()
        medicines.addAll(rx.medicines)
    }

    fun buildDraft(): PrescriptionItem {
        val allMeds = medicines.toMutableList()
        if (medName.isNotBlank()) {
            allMeds.add(
                MedicineEntry(
                    name = medName.trim(),
                    dosage = medDosage.trim(),
                    frequency = medFrequency.trim(),
                    duration = medDuration.trim(),
                    instruction = medInstruction.trim()
                )
            )
        }
        return PrescriptionItem(
            id = editingRxId,
            tokenId = linkedTokenId,
            tokenNumber = linkedTokenNumber,
            deskId = state.activeDesk.id,
            doctorName = doctorName.trim().ifBlank { state.activeDesk.name },
            patientName = patientName.trim().ifBlank {
                if (linkedTokenNumber > 0) "Token #$linkedTokenNumber Patient" else "Patient"
            },
            patientAgeGender = patientAgeGender.trim(),
            vitals = vitals.trim(),
            diagnosis = diagnosis.trim(),
            medicines = allMeds,
            advisoryNotes = advisoryNotes.trim(),
            labTests = labTests.trim(),
            followUpDate = followUpDate.trim(),
            issuedAtMillis = if (editingRxId > 0L) {
                state.prescriptions.firstOrNull { it.id == editingRxId }?.issuedAtMillis
                    ?: System.currentTimeMillis()
            } else {
                System.currentTimeMillis()
            }
        )
    }

    LaunchedEffect(autoFillTokenKey) {
        if (autoFillTokenKey > 0L && state.currentServing != null) {
            loadFromServing()
        }
    }

    val filteredHistory = remember(state.prescriptions, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) state.prescriptions
        else state.prescriptions.filter {
            it.patientName.lowercase().contains(q) ||
                it.diagnosis.lowercase().contains(q) ||
                it.doctorName.lowercase().contains(q) ||
                (it.tokenNumber > 0 && it.tokenNumber.toString().contains(q))
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Active serving quick-link banner
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (state.currentServing != null) RoyalBlueSoft else ClinicalSurfaceAlt,
                border = BorderStroke(
                    1.dp,
                    if (state.currentServing != null) RoyalBlue.copy(alpha = 0.35f) else ClinicalBorder
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MedicalServices,
                            contentDescription = null,
                            tint = if (state.currentServing != null) RoyalBlue else SlateMuted,
                            modifier = Modifier.size(22.dp)
                        )
                        Column {
                            Text(
                                text = if (state.currentServing != null) {
                                    "Serving Token #${state.currentServing.tokenNumber}"
                                } else {
                                    "Walk-in / Manual Prescription"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = InkDark
                            )
                            Text(
                                text = state.currentServing?.patientName?.ifBlank { state.activeDesk.name }
                                    ?: "Call a token or type patient details below",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (state.currentServing != null) {
                        Button(
                            onClick = { loadFromServing() },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("rx_load_serving_button")
                        ) {
                            Text("Load Patient", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }

        // Patient & Clinical Details Card
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ClinicalSurface,
                border = BorderStroke(1.dp, ClinicalBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (editingRxId > 0L) "Edit Prescription" else "New Prescription & Advisory",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = DeepIndigo
                        )
                        TextButton(
                            onClick = { clearForm() },
                            modifier = Modifier.testTag("rx_clear_form_button")
                        ) {
                            Text("Clear", color = RoyalBlue, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    if (linkedTokenNumber > 0) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = EmeraldSoft
                        ) {
                            Text(
                                text = "Linked to Token #$linkedTokenNumber",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldDark,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = doctorName,
                        onValueChange = { if (it.length <= 80) doctorName = it },
                        label = { Text("Doctor / Desk Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rx_doctor_name_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = patientName,
                            onValueChange = { if (it.length <= 100) patientName = it },
                            label = { Text("Patient Name *") },
                            leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("rx_patient_name_input")
                        )
                        OutlinedTextField(
                            value = patientAgeGender,
                            onValueChange = { if (it.length <= 40) patientAgeGender = it },
                            label = { Text("Age / Gender") },
                            placeholder = { Text("32 / M") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("rx_age_gender_input")
                        )
                    }

                    OutlinedTextField(
                        value = vitals,
                        onValueChange = { if (it.length <= 120) vitals = it },
                        label = { Text("Vitals (BP / Temp / Pulse / Wt)") },
                        placeholder = { Text("e.g. BP 120/80 · Temp 99°F · Wt 68kg") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rx_vitals_input")
                    )

                    OutlinedTextField(
                        value = diagnosis,
                        onValueChange = { if (it.length <= 300) diagnosis = it },
                        label = { Text("Symptoms / Diagnosis") },
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rx_diagnosis_input")
                    )
                }
            }
        }

        // Medicines Builder Card
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ClinicalSurface,
                border = BorderStroke(1.dp, ClinicalBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "℞ Medicines (${medicines.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = DeepIndigo
                    )

                    // Added medicines list
                    if (medicines.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            medicines.forEachIndexed { idx, m ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = ClinicalSurfaceAlt,
                                    border = BorderStroke(1.dp, ClinicalBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${idx + 1}. ${m.name}${if (m.dosage.isNotBlank()) " · ${m.dosage}" else ""}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = InkDark
                                            )
                                            Text(
                                                text = listOf(m.frequency, m.duration, m.instruction)
                                                    .filter { it.isNotBlank() }
                                                    .joinToString(" · "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = SlateBody
                                            )
                                        }
                                        IconButton(
                                            onClick = { medicines.removeAt(idx) },
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = "Remove medicine",
                                                tint = CrimsonNoShow
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = ClinicalBorder)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = medName,
                            onValueChange = { if (it.length <= 100) medName = it },
                            label = { Text("Medicine Name") },
                            placeholder = { Text("Tab Panadol") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.5f)
                                .testTag("rx_med_name_input")
                        )
                        OutlinedTextField(
                            value = medDosage,
                            onValueChange = { if (it.length <= 60) medDosage = it },
                            label = { Text("Strength/Dose") },
                            placeholder = { Text("500mg") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("rx_med_dosage_input")
                        )
                    }

                    Text(
                        text = "Frequency",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = SlateBody
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PrescriptionPresets.frequencies.forEach { freq ->
                            FilterChip(
                                selected = medFrequency == freq,
                                onClick = { medFrequency = freq },
                                label = { Text(freq) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = RoyalBlueSoft,
                                    selectedLabelColor = RoyalBlue
                                )
                            )
                        }
                    }

                    Text(
                        text = "Duration",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = SlateBody
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PrescriptionPresets.durations.forEach { dur ->
                            FilterChip(
                                selected = medDuration == dur,
                                onClick = { medDuration = dur },
                                label = { Text(dur) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = RoyalBlueSoft,
                                    selectedLabelColor = RoyalBlue
                                )
                            )
                        }
                    }

                    OutlinedTextField(
                        value = medInstruction,
                        onValueChange = { if (it.length <= 120) medInstruction = it },
                        label = { Text("Instruction / Timing (English / اردو)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rx_med_instruction_input")
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PrescriptionPresets.instructions.forEach { inst ->
                            FilterChip(
                                selected = medInstruction == inst,
                                onClick = { medInstruction = inst },
                                label = { Text(inst, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = RoyalBlueSoft,
                                    selectedLabelColor = RoyalBlue
                                )
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            if (medName.isBlank()) {
                                onShowMessage("Enter medicine name first")
                            } else if (medicines.size >= 25) {
                                onShowMessage("Maximum 25 medicines per prescription")
                            } else {
                                medicines.add(
                                    MedicineEntry(
                                        name = medName.trim(),
                                        dosage = medDosage.trim(),
                                        frequency = medFrequency.trim(),
                                        duration = medDuration.trim(),
                                        instruction = medInstruction.trim()
                                    )
                                )
                                medName = ""
                                medDosage = ""
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, RoyalBlue),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rx_add_medicine_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = RoyalBlue)
                        Spacer(Modifier.width(6.dp))
                        Text("Add Medicine to Prescription", color = RoyalBlue, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Advisory, Lab Tests & Follow-Up Card
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ClinicalSurface,
                border = BorderStroke(1.dp, ClinicalBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Medicine Advisory & Follow-Up",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = DeepIndigo
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PrescriptionPresets.advisorySnippets.forEach { (snippet, label) ->
                            FilterChip(
                                selected = advisoryNotes.contains(snippet),
                                onClick = {
                                    if (!advisoryNotes.contains(snippet)) {
                                        val next = if (advisoryNotes.isBlank()) snippet else "$advisoryNotes\n• $snippet"
                                        if (next.length <= 800) advisoryNotes = next
                                    }
                                },
                                label = { Text("+ $label") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = EmeraldSoft,
                                    selectedLabelColor = EmeraldDark
                                )
                            )
                        }
                    }

                    OutlinedTextField(
                        value = advisoryNotes,
                        onValueChange = { if (it.length <= 800) advisoryNotes = it },
                        label = { Text("Medicine Advisory, Diet & Precautions") },
                        placeholder = { Text("Dosage cautions, food restrictions, red-flag signs...") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rx_advisory_input")
                    )

                    OutlinedTextField(
                        value = labTests,
                        onValueChange = { if (it.length <= 300) labTests = it },
                        label = { Text("Recommended Lab Tests (Optional)") },
                        placeholder = { Text("e.g. CBC, Fasting Sugar, LFTs, X-Ray Chest") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rx_lab_tests_input")
                    )

                    OutlinedTextField(
                        value = followUpDate,
                        onValueChange = { if (it.length <= 40) followUpDate = it },
                        label = { Text("Follow-Up Visit") },
                        placeholder = { Text("e.g. After 5 days / 26 Dec 2026") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rx_followup_input")
                    )

                    Spacer(Modifier.height(4.dp))

                    Button(
                        onClick = {
                            val draft = buildDraft()
                            if (draft.patientName.isBlank()) {
                                onShowMessage("Enter patient name")
                                return@Button
                            }
                            onSavePrescription(draft) { saved ->
                                editingRxId = saved.id
                                if (medName.isNotBlank()) {
                                    medicines.clear()
                                    medicines.addAll(saved.medicines)
                                    medName = ""
                                    medDosage = ""
                                }
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("rx_save_button")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (editingRxId > 0L) "Update Prescription (Cloud Sync)" else "Save Prescription (Cloud Sync)",
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Dual Print / PDF Export row: Thermal 80mm + Full Page A4
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val draft = buildDraft()
                                printPrescriptionHtml(
                                    context = context,
                                    html = PrescriptionFormatter.buildThermalReceiptHtml(
                                        clinicName = state.settings.clinicName,
                                        rx = draft,
                                        logoBase64DataUrl = logoDataUrl
                                    ),
                                    jobName = "Rx_Thermal_${draft.tokenNumber.takeIf { it > 0 } ?: draft.id}",
                                    isThermal = true
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("rx_print_thermal_button")
                        ) {
                            Icon(Icons.Rounded.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Thermal PDF/Print", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        Button(
                            onClick = {
                                val draft = buildDraft()
                                printPrescriptionHtml(
                                    context = context,
                                    html = PrescriptionFormatter.buildFullPagePdfHtml(
                                        clinicName = state.settings.clinicName,
                                        rx = draft,
                                        logoBase64DataUrl = logoDataUrl
                                    ),
                                    jobName = "Rx_FullPage_${draft.tokenNumber.takeIf { it > 0 } ?: draft.id}",
                                    isThermal = false
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = DeepIndigo),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("rx_print_fullpage_button")
                        ) {
                            Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Full Page PDF", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val draft = buildDraft()
                            sharePrescriptionText(
                                context = context,
                                clinicName = state.settings.clinicName,
                                rx = draft
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rx_share_button")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share via WhatsApp / SMS")
                    }
                }
            }
        }

        // Saved Prescriptions History
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Saved Prescriptions (${filteredHistory.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = InkDark,
                    modifier = Modifier.padding(top = 6.dp)
                )
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search patient, diagnosis, or token #...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rx_history_search")
                )
            }
        }

        if (filteredHistory.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ClinicalSurface,
                    border = BorderStroke(1.dp, ClinicalBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No prescriptions saved yet. Write and save one above to sync across phone and laptop.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateMuted,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            }
        } else {
            items(filteredHistory, key = { it.id }) { rx ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ClinicalSurface,
                    border = BorderStroke(1.dp, ClinicalBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rx.patientName + if (rx.patientAgeGender.isNotBlank()) " (${rx.patientAgeGender})" else "",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = InkDark
                                )
                                Text(
                                    text = buildString {
                                        if (rx.tokenNumber > 0) append("Token #${rx.tokenNumber} · ")
                                        if (rx.doctorName.isNotBlank()) append("${rx.doctorName} · ")
                                        append(PrescriptionFormatter.formatDateTime(rx.issuedAtMillis))
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateMuted
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = RoyalBlueSoft
                            ) {
                                Text(
                                    text = "${rx.medicines.size} Med(s)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = RoyalBlue,
                                    fontFamily = JetBrainsMono,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        if (rx.diagnosis.isNotBlank()) {
                            Text(
                                text = "Dx: ${rx.diagnosis}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = SlateBody,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { loadPrescriptionForEdit(rx) }) {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Edit")
                            }
                            TextButton(
                                onClick = {
                                    printPrescriptionHtml(
                                        context = context,
                                        html = PrescriptionFormatter.buildThermalReceiptHtml(
                                            clinicName = state.settings.clinicName,
                                            rx = rx,
                                            logoBase64DataUrl = logoDataUrl
                                        ),
                                        jobName = "Rx_Thermal_${rx.tokenNumber.takeIf { it > 0 } ?: rx.id}",
                                        isThermal = true
                                    )
                                }
                            ) {
                                Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Thermal")
                            }
                            TextButton(
                                onClick = {
                                    printPrescriptionHtml(
                                        context = context,
                                        html = PrescriptionFormatter.buildFullPagePdfHtml(
                                            clinicName = state.settings.clinicName,
                                            rx = rx,
                                            logoBase64DataUrl = logoDataUrl
                                        ),
                                        jobName = "Rx_FullPage_${rx.tokenNumber.takeIf { it > 0 } ?: rx.id}",
                                        isThermal = false
                                    )
                                }
                            ) {
                                Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("A4 PDF")
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(
                                onClick = { deleteCandidate = rx },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete prescription",
                                    tint = CrimsonNoShow
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    deleteCandidate?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Delete Prescription?") },
            text = { Text("Remove prescription for ${target.patientName} from cloud records?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeletePrescription(target.id)
                        if (editingRxId == target.id) clearForm()
                        deleteCandidate = null
                    }
                ) {
                    Text("Delete", color = CrimsonNoShow, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) { Text("Cancel") }
            }
        )
    }
}

private fun loadBrandLogoDataUrl(context: Context): String? {
    return try {
        val bitmap = BitmapFactory.decodeResource(context.resources, R.drawable.brand_logo_medlab)
            ?: return null
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
        val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        "data:image/png;base64,$b64"
    } catch (_: Exception) {
        null
    }
}

private fun printPrescriptionHtml(
    context: Context,
    html: String,
    jobName: String,
    isThermal: Boolean
) {
    val webView = WebView(context)
    webView.settings.javaScriptEnabled = false
    webView.webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView?, url: String?) {
            val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
            val adapter = webView.createPrintDocumentAdapter(jobName)
            val attrsBuilder = PrintAttributes.Builder()
            if (isThermal) {
                // 80mm thermal roll width (~3.15 in = 3150 mils), tall continuous roll height
                val thermalSize = PrintAttributes.MediaSize(
                    "THERMAL_80MM",
                    "Thermal 80mm Receipt",
                    3150,
                    11800
                )
                attrsBuilder.setMediaSize(thermalSize)
                attrsBuilder.setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            } else {
                attrsBuilder.setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                attrsBuilder.setMinMargins(PrintAttributes.Margins(250, 250, 250, 250))
            }
            printManager.print(jobName, adapter, attrsBuilder.build())
        }
    }
    webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
}

private fun sharePrescriptionText(
    context: Context,
    clinicName: String,
    rx: PrescriptionItem
) {
    val text = PrescriptionFormatter.buildShareText(clinicName, rx)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "$clinicName - Prescription (${rx.patientName})")
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Share Prescription"))
}
