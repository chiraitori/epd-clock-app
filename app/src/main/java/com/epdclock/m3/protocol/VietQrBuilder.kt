package com.epdclock.m3.protocol

/**
 * Pure-Kotlin EMVCo / Napas VietQR payload builder (zero Android dependencies).
 */
object VietQrBuilder {

  data class BankOption(
    val shortName: String,
    val bin: String,
    val fullName: String,
  )

  val BANKS: List<BankOption> = listOf(
    BankOption("Vietcombank", "970436", "NH TMCP Ngoại Thương VN"),
    BankOption("Techcombank", "970407", "NH TMCP Kỹ Thương VN"),
    BankOption("MB Bank", "970422", "NH TMCP Quân Đội"),
    BankOption("BIDV", "970418", "NH TMCP Đầu Tư & Phát Triển"),
    BankOption("VietinBank", "970415", "NH TMCP Công Thương VN"),
    BankOption("ACB", "970416", "NH TMCP Á Châu"),
    BankOption("VPBank", "970432", "NH TMCP Việt Nam Thịnh Vượng"),
    BankOption("TPBank", "970423", "NH TMCP Tiên Phong"),
    BankOption("Agribank", "970405", "NH Nông Nghiệp & PTNT"),
    BankOption("Sacombank", "970403", "NH TMCP Sài Gòn Thương Tín"),
    BankOption("VIB", "970441", "NH TMCP Quốc Tế VN"),
    BankOption("HDBank", "970437", "NH TMCP Phát Triển TP.HCM"),
    BankOption("MSB", "970426", "NH TMCP Hàng Hải VN"),
    BankOption("OCB", "970448", "NH TMCP Phương Đông"),
    BankOption("SHB", "970443", "NH TMCP Sài Gòn - Hà Nội"),
    BankOption("Cake", "546034", "NH số Cake by VPBank"),
    BankOption("Timo", "963388", "NH số Timo by BVBank"),
  )

  fun buildPayload(
    bankBin: String,
    accountNumber: String,
    amountVnd: Long? = null,
    purpose: String = "",
  ): String {
    val cleanBin = bankBin.trim()
    val cleanAcc = accountNumber.trim().replace(" ", "")
    require(cleanBin.isNotEmpty() && cleanAcc.isNotEmpty()) { "Thiếu mã ngân hàng hoặc số tài khoản" }

    val beneficiary = tlv("00", cleanBin) + tlv("01", cleanAcc)
    val service = tlv("00", "A000000727") + tlv("01", beneficiary) + tlv("02", "QRIBFTTA")

    val sb = StringBuilder()
    sb.append(tlv("00", "01"))
    sb.append(tlv("01", if (amountVnd != null && amountVnd > 0L) "12" else "11"))
    sb.append(tlv("38", service))
    sb.append(tlv("53", "704"))
    if (amountVnd != null && amountVnd > 0L) {
      sb.append(tlv("54", amountVnd.toString()))
    }
    sb.append(tlv("58", "VN"))
    val cleanPurpose = purpose.trim().take(40)
    if (cleanPurpose.isNotEmpty()) {
      sb.append(tlv("62", tlv("08", cleanPurpose)))
    }
    sb.append("6304")
    val crc = crc16CcittFalse(sb.toString().toByteArray(Charsets.UTF_8))
    sb.append("%04X".format(crc))
    return sb.toString()
  }

  private fun tlv(id: String, value: String): String {
    val len = value.toByteArray(Charsets.UTF_8).size
    return "$id${"%02d".format(len)}$value"
  }

  fun crc16CcittFalse(bytes: ByteArray): Int {
    var crc = 0xFFFF
    for (b in bytes) {
      crc = crc xor ((b.toInt() and 0xFF) shl 8)
      repeat(8) {
        crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x1021) and 0xFFFF else (crc shl 1) and 0xFFFF
      }
    }
    return crc and 0xFFFF
  }
}
