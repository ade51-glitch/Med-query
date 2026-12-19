package com.example.data.model

import androidx.annotation.Keep
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Keep
data class MedicineEntry(
    val name: String = "",
    val dosage: String = "",
    val frequency: String = "1-0-1",
    val duration: String = "5 Days",
    val instruction: String = "After meal / کھانے کے بعد"
)

@Keep
data class PrescriptionItem(
    val id: Long = 0L,
    val tokenId: Long = 0L,
    val tokenNumber: Int = 0,
    val deskId: Long = 1L,
    val doctorName: String = "",
    val patientName: String = "",
    val patientAgeGender: String = "",
    val vitals: String = "",
    val diagnosis: String = "",
    val medicines: List<MedicineEntry> = emptyList(),
    val advisoryNotes: String = "",
    val labTests: String = "",
    val followUpDate: String = "",
    val issuedAtMillis: Long = System.currentTimeMillis()
)

object PrescriptionPresets {
    val frequencies = listOf(
        "1-0-1",
        "1-1-1",
        "1-0-0",
        "0-0-1",
        "OD",
        "BD",
        "TDS",
        "QID",
        "SOS"
    )

    val durations = listOf(
        "3 Days",
        "5 Days",
        "7 Days",
        "10 Days",
        "14 Days",
        "1 Month",
        "Continue"
    )

    val instructions = listOf(
        "After meal / کھانے کے بعد",
        "Before meal / کھانے سے پہلے",
        "At bedtime / سوتے وقت",
        "With warm water / نیم گرم پانی سے",
        "Empty stomach / خالی پیٹ",
        "As needed / ضرورت کے وقت"
    )

    val advisorySnippets = listOf(
        "Drink plenty of warm fluids & take bed rest." to "Rest & Fluids",
        "Avoid oily, spicy & fried food." to "Light Diet",
        "Complete full antibiotic course; do not stop early." to "Complete Course",
        "Monitor blood pressure daily & reduce salt intake." to "BP Advice",
        "Check fasting sugar regularly & avoid sweets." to "Sugar Care",
        "Return immediately if high fever, chest pain or breathing difficulty." to "Red Flag",
        "گرم پانی، سوپ اور مکمل آرام کریں۔ تلی ہوئی چیزوں سے پرہیز کریں۔" to "اردو ہدایت"
    )
}

object PrescriptionFormatter {

    fun formatDateTime(millis: Long): String {
        val fmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US)
        return fmt.format(Date(millis))
    }

    private fun esc(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    fun buildShareText(clinicName: String, rx: PrescriptionItem): String {
        val sb = StringBuilder()
        sb.appendLine("*${clinicName.uppercase()}*")
        if (rx.doctorName.isNotBlank()) sb.appendLine("Doctor: ${rx.doctorName}")
        sb.appendLine("Date: ${formatDateTime(rx.issuedAtMillis)}")
        if (rx.tokenNumber > 0) sb.appendLine("Token #: ${rx.tokenNumber}")
        sb.appendLine("Patient: ${rx.patientName}${if (rx.patientAgeGender.isNotBlank()) " (${rx.patientAgeGender})" else ""}")
        if (rx.vitals.isNotBlank()) sb.appendLine("Vitals: ${rx.vitals}")
        if (rx.diagnosis.isNotBlank()) sb.appendLine("Diagnosis: ${rx.diagnosis}")
        sb.appendLine()
        sb.appendLine("*Rx / Medicines:*")
        if (rx.medicines.isEmpty()) {
            sb.appendLine("— None prescribed —")
        } else {
            rx.medicines.forEachIndexed { idx, m ->
                val parts = listOfNotNull(
                    m.dosage.takeIf { it.isNotBlank() },
                    m.frequency.takeIf { it.isNotBlank() },
                    m.duration.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                sb.appendLine("${idx + 1}. ${m.name}${if (parts.isNotBlank()) " ($parts)" else ""}")
                if (m.instruction.isNotBlank()) sb.appendLine("   ↳ ${m.instruction}")
            }
        }
        if (rx.labTests.isNotBlank()) {
            sb.appendLine()
            sb.appendLine("*Lab Tests:* ${rx.labTests}")
        }
        if (rx.advisoryNotes.isNotBlank()) {
            sb.appendLine()
            sb.appendLine("*Medicine Advisory / Advice:*")
            sb.appendLine(rx.advisoryNotes)
        }
        if (rx.followUpDate.isNotBlank()) {
            sb.appendLine()
            sb.appendLine("*Follow-Up:* ${rx.followUpDate}")
        }
        sb.appendLine()
        sb.append("Powered by ML Med Lab · Because We Care")
        return sb.toString()
    }

    /**
     * 80mm continuous thermal receipt HTML format (works cleanly with Bluetooth/USB thermal printers & PDF).
     */
    fun buildThermalReceiptHtml(
        clinicName: String,
        rx: PrescriptionItem,
        logoBase64DataUrl: String? = null
    ): String {
        val logoHtml = if (!logoBase64DataUrl.isNullOrBlank()) {
            "<img src='$logoBase64DataUrl' style='max-height:28px;max-width:160px;object-fit:contain;margin-bottom:4px;' />"
        } else ""

        val medsHtml = if (rx.medicines.isEmpty()) {
            "<div class='muted' style='padding:6px 0;'>No medicines listed.</div>"
        } else {
            rx.medicines.mapIndexed { idx, m ->
                val meta = listOf(m.dosage, m.frequency, m.duration)
                    .filter { it.isNotBlank() }
                    .joinToString(" | ")
                """
                <div class='med'>
                  <div class='med-name'>${idx + 1}. ${esc(m.name)}</div>
                  ${if (meta.isNotBlank()) "<div class='med-meta'>${esc(meta)}</div>" else ""}
                  ${if (m.instruction.isNotBlank()) "<div class='med-inst'>&rarr; ${esc(m.instruction)}</div>" else ""}
                </div>
                """.trimIndent()
            }.joinToString("")
        }

        return """<!DOCTYPE html>
<html>
<head>
<meta charset='utf-8'/>
<title>Rx_Thermal_${rx.tokenNumber.takeIf { it > 0 } ?: rx.id}</title>
<style>
  @page { size: 80mm auto; margin: 2mm; }
  * { box-sizing: border-box; }
  body {
    font-family: 'Courier New', Arial, sans-serif;
    color: #000;
    margin: 0 auto;
    padding: 8px 6px;
    max-width: 74mm;
    font-size: 11px;
    line-height: 1.35;
  }
  .center { text-align: center; }
  .clinic { font-size: 14px; font-weight: 900; text-transform: uppercase; letter-spacing: 0.6px; }
  .sub { font-size: 10px; font-weight: 700; margin-top: 2px; }
  .tag {
    display: inline-block;
    border: 1px solid #000;
    padding: 2px 8px;
    font-weight: 900;
    font-size: 10px;
    margin: 5px 0;
    letter-spacing: 0.8px;
  }
  hr { border: none; border-top: 1px dashed #000; margin: 7px 0; }
  .row { display: flex; justify-content: space-between; gap: 6px; font-size: 10.5px; }
  .label { font-weight: 700; }
  .sec-title { font-size: 11px; font-weight: 900; text-transform: uppercase; margin: 4px 0 3px; border-bottom: 1px solid #000; padding-bottom: 2px; }
  .med { padding: 4px 0; border-bottom: 1px dotted #555; }
  .med:last-child { border-bottom: none; }
  .med-name { font-weight: 900; font-size: 11.5px; }
  .med-meta { font-size: 10px; font-weight: 700; margin-top: 1px; }
  .med-inst { font-size: 10px; margin-top: 1px; }
  .box { border: 1px dashed #000; padding: 5px 6px; margin-top: 5px; white-space: pre-wrap; font-size: 10.5px; }
  .muted { color: #333; font-size: 10px; }
  .footer { text-align: center; margin-top: 8px; font-size: 9.5px; }
</style>
</head>
<body>
  <div class='center'>
    $logoHtml
    <div class='clinic'>${esc(clinicName)}</div>
    ${if (rx.doctorName.isNotBlank()) "<div class='sub'>${esc(rx.doctorName)}</div>" else ""}
    <div class='tag'>PRESCRIPTION / ADVISORY</div>
  </div>
  <hr/>
  <div class='row'><span><span class='label'>Token:</span> ${if (rx.tokenNumber > 0) "#${rx.tokenNumber}" else "Walk-in"}</span><span>${esc(formatDateTime(rx.issuedAtMillis))}</span></div>
  <div style='margin-top:2px;'><span class='label'>Patient:</span> ${esc(rx.patientName)}${if (rx.patientAgeGender.isNotBlank()) " (${esc(rx.patientAgeGender)})" else ""}</div>
  ${if (rx.vitals.isNotBlank()) "<div><span class='label'>Vitals:</span> ${esc(rx.vitals)}</div>" else ""}
  ${if (rx.diagnosis.isNotBlank()) "<div style='margin-top:3px;'><span class='label'>Diagnosis:</span> ${esc(rx.diagnosis)}</div>" else ""}
  <hr/>
  <div class='sec-title'>&#8478; Medicines</div>
  $medsHtml
  ${if (rx.labTests.isNotBlank()) "<div class='sec-title' style='margin-top:6px;'>Recommended Lab Tests</div><div style='white-space:pre-wrap;'>${esc(rx.labTests)}</div>" else ""}
  ${if (rx.advisoryNotes.isNotBlank()) "<div class='sec-title' style='margin-top:6px;'>Medicine Advisory &amp; Advice</div><div class='box'>${esc(rx.advisoryNotes)}</div>" else ""}
  ${if (rx.followUpDate.isNotBlank()) "<hr/><div class='center' style='font-weight:900;'>Follow-Up: ${esc(rx.followUpDate)}</div>" else ""}
  <hr/>
  <div class='footer'>
    <div style='margin-bottom:14px;'>Doctor Signature: ________________</div>
    <div><strong>Get Well Soon!</strong></div>
    <div>ML Med Lab &middot; Because We Care</div>
  </div>
</body>
</html>"""
    }

    /**
     * Full-Page A4 printable/PDF prescription letterhead HTML format.
     */
    fun buildFullPagePdfHtml(
        clinicName: String,
        rx: PrescriptionItem,
        logoBase64DataUrl: String? = null
    ): String {
        val logoHtml = if (!logoBase64DataUrl.isNullOrBlank()) {
            "<img src='$logoBase64DataUrl' style='max-height:46px;max-width:190px;object-fit:contain;' />"
        } else {
            "<div style='font-weight:900;color:#2E93CF;font-size:15px;'>ML MED LAB</div>"
        }

        val medRows = if (rx.medicines.isEmpty()) {
            "<tr><td colspan='5' style='text-align:center;color:#64748B;padding:16px;'>No medicines listed on this prescription.</td></tr>"
        } else {
            rx.medicines.mapIndexed { idx, m ->
                """
                <tr>
                  <td style='text-align:center;font-weight:700;'>${idx + 1}</td>
                  <td><strong>${esc(m.name)}</strong>${if (m.dosage.isNotBlank()) "<div class='small-muted'>${esc(m.dosage)}</div>" else ""}</td>
                  <td class='mono'>${esc(m.frequency.ifBlank { "—" })}</td>
                  <td>${esc(m.duration.ifBlank { "—" })}</td>
                  <td>${esc(m.instruction.ifBlank { "—" })}</td>
                </tr>
                """.trimIndent()
            }.joinToString("")
        }

        return """<!DOCTYPE html>
<html>
<head>
<meta charset='utf-8'/>
<title>Prescription_${rx.tokenNumber.takeIf { it > 0 } ?: rx.id}</title>
<style>
  @page { size: A4; margin: 12mm; }
  * { box-sizing: border-box; }
  body {
    font-family: Arial, 'Segoe UI', sans-serif;
    color: #0F172A;
    margin: 0;
    padding: 0;
    font-size: 12.5px;
    line-height: 1.45;
  }
  .page {
    min-height: 268mm;
    display: flex;
    flex-direction: column;
    border: 1.5px solid #DCE8F2;
    border-radius: 10px;
    overflow: hidden;
  }
  .header {
    background: linear-gradient(135deg, #165A8A 0%, #2E93CF 100%);
    color: #FFFFFF;
    padding: 18px 22px;
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: 16px;
  }
  .clinic-title { font-size: 22px; font-weight: 800; letter-spacing: 0.3px; }
  .doctor-sub { font-size: 13px; opacity: 0.92; margin-top: 3px; font-weight: 600; }
  .logo-box {
    background: #FFFFFF;
    padding: 6px 12px;
    border-radius: 8px;
    display: flex;
    align-items: center;
    justify-content: center;
  }
  .meta-strip {
    display: grid;
    grid-template-columns: 2fr 1.2fr 1fr 1.3fr;
    gap: 10px;
    background: #F2F7FB;
    border-bottom: 1.5px solid #DCE8F2;
    padding: 12px 22px;
  }
  .meta-lbl { font-size: 10px; font-weight: 700; text-transform: uppercase; color: #64748B; letter-spacing: 0.5px; }
  .meta-val { font-size: 13px; font-weight: 700; color: #0F172A; margin-top: 2px; }
  .content { padding: 18px 22px; flex: 1; }
  .info-row {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 14px;
    margin-bottom: 16px;
  }
  .info-card {
    border: 1px solid #DCE8F2;
    background: #FAFCFE;
    border-radius: 8px;
    padding: 10px 14px;
  }
  .info-card .lbl { font-size: 10px; font-weight: 800; text-transform: uppercase; color: #165A8A; letter-spacing: 0.6px; }
  .info-card .val { margin-top: 4px; font-size: 12.5px; white-space: pre-wrap; }
  .rx-heading {
    display: flex;
    align-items: baseline;
    gap: 8px;
    margin: 8px 0 8px;
    border-bottom: 2px solid #2E93CF;
    padding-bottom: 5px;
  }
  .rx-symbol { font-size: 28px; font-weight: 900; color: #2E93CF; line-height: 1; }
  .rx-title { font-size: 14px; font-weight: 800; color: #165A8A; text-transform: uppercase; letter-spacing: 0.7px; }
  table { width: 100%; border-collapse: collapse; margin-top: 6px; }
  th {
    background: #E8F4FC;
    color: #165A8A;
    font-size: 11px;
    text-transform: uppercase;
    letter-spacing: 0.4px;
    padding: 9px 10px;
    border: 1px solid #B7DDF3;
    text-align: left;
  }
  td {
    border: 1px solid #DCE8F2;
    padding: 9px 10px;
    vertical-align: top;
  }
  .mono { font-family: 'Courier New', monospace; font-weight: 700; }
  .small-muted { font-size: 11px; color: #64748B; margin-top: 2px; }
  .advisory-box {
    margin-top: 18px;
    border: 1.5px solid #2E93CF;
    background: #F2F7FB;
    border-radius: 8px;
    padding: 12px 14px;
  }
  .advisory-title { font-size: 11px; font-weight: 800; text-transform: uppercase; color: #165A8A; letter-spacing: 0.6px; margin-bottom: 5px; }
  .advisory-body { white-space: pre-wrap; font-size: 12.5px; }
  .follow-strip {
    margin-top: 14px;
    display: flex;
    justify-content: space-between;
    align-items: center;
    background: #ECFDF5;
    border: 1px solid #A7F3D0;
    color: #065F46;
    border-radius: 8px;
    padding: 10px 14px;
    font-weight: 700;
  }
  .footer {
    border-top: 1.5px solid #DCE8F2;
    padding: 16px 22px;
    display: flex;
    justify-content: space-between;
    align-items: flex-end;
    background: #FAFCFE;
  }
  .sig-box { text-align: center; min-width: 190px; }
  .sig-line { border-top: 1.5px solid #0F172A; margin-top: 32px; padding-top: 5px; font-size: 11.5px; font-weight: 700; }
  .brand-foot { font-size: 11px; color: #64748B; }
</style>
</head>
<body>
  <div class='page'>
    <div class='header'>
      <div>
        <div class='clinic-title'>${esc(clinicName)}</div>
        <div class='doctor-sub'>${esc(rx.doctorName.ifBlank { "Medical Consultation & Prescription" })}</div>
      </div>
      <div class='logo-box'>$logoHtml</div>
    </div>

    <div class='meta-strip'>
      <div>
        <div class='meta-lbl'>Patient Name</div>
        <div class='meta-val'>${esc(rx.patientName)}</div>
      </div>
      <div>
        <div class='meta-lbl'>Age / Gender</div>
        <div class='meta-val'>${esc(rx.patientAgeGender.ifBlank { "—" })}</div>
      </div>
      <div>
        <div class='meta-lbl'>Token #</div>
        <div class='meta-val mono'>${if (rx.tokenNumber > 0) "#${rx.tokenNumber}" else "Walk-in"}</div>
      </div>
      <div>
        <div class='meta-lbl'>Date &amp; Time</div>
        <div class='meta-val'>${esc(formatDateTime(rx.issuedAtMillis))}</div>
      </div>
    </div>

    <div class='content'>
      ${if (rx.vitals.isNotBlank() || rx.diagnosis.isNotBlank()) """
      <div class='info-row'>
        <div class='info-card'>
          <div class='lbl'>Clinical Vitals</div>
          <div class='val'>${esc(rx.vitals.ifBlank { "Not recorded" })}</div>
        </div>
        <div class='info-card'>
          <div class='lbl'>Symptoms / Diagnosis</div>
          <div class='val'>${esc(rx.diagnosis.ifBlank { "Not specified" })}</div>
        </div>
      </div>
      """ else ""}

      <div class='rx-heading'>
        <span class='rx-symbol'>&#8478;</span>
        <span class='rx-title'>Prescribed Medicines</span>
      </div>

      <table>
        <thead>
          <tr>
            <th style='width:38px;text-align:center;'>#</th>
            <th>Medicine &amp; Strength</th>
            <th style='width:95px;'>Frequency</th>
            <th style='width:90px;'>Duration</th>
            <th>Instructions / Timing</th>
          </tr>
        </thead>
        <tbody>
          $medRows
        </tbody>
      </table>

      ${if (rx.labTests.isNotBlank()) """
      <div class='info-card' style='margin-top:16px;'>
        <div class='lbl'>Recommended Laboratory Tests / Investigations</div>
        <div class='val'>${esc(rx.labTests)}</div>
      </div>
      """ else ""}

      ${if (rx.advisoryNotes.isNotBlank()) """
      <div class='advisory-box'>
        <div class='advisory-title'>Medicine Advisory &amp; Patient Precautions</div>
        <div class='advisory-body'>${esc(rx.advisoryNotes)}</div>
      </div>
      """ else ""}

      ${if (rx.followUpDate.isNotBlank()) """
      <div class='follow-strip'>
        <span>Recommended Follow-Up Visit</span>
        <span>${esc(rx.followUpDate)}</span>
      </div>
      """ else ""}
    </div>

    <div class='footer'>
      <div class='brand-foot'>
        <strong>Rx ID:</strong> #${rx.id}<br/>
        Created with Clinic Queue &middot; <strong>ML Med Lab — Because We Care</strong>
      </div>
      <div class='sig-box'>
        <div class='sig-line'>${esc(rx.doctorName.ifBlank { "Authorized Doctor Signature" })}</div>
      </div>
    </div>
  </div>
</body>
</html>"""
    }
}
