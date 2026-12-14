package com.epdclock.m3.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.StickyNote2
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.epdclock.m3.ble.ConnectionState
import com.epdclock.m3.ble.DateMark
import com.epdclock.m3.ble.ProtocolType
import com.epdclock.m3.ui.ClockViewModel
import com.epdclock.m3.ui.components.AppOutlinedButton
import com.epdclock.m3.ui.components.AppPrimaryButton
import com.epdclock.m3.ui.components.AppTonalButton
import com.epdclock.m3.ui.components.InfoRow
import com.epdclock.m3.ui.components.SectionCard
import com.epdclock.m3.ui.components.SelectablePillButton
import java.time.LocalDate
import java.time.format.DateTimeParseException

private data class DateMarkDraft(val date: String = "", val text: String = "")

@Composable
fun PlannerScreen(viewModel: ClockViewModel, modifier: Modifier = Modifier) {
  val connection by viewModel.connectionState.collectAsStateWithLifecycle()
  val todos by viewModel.todos.collectAsStateWithLifecycle()
  val marks by viewModel.dateMarks.collectAsStateWithLifecycle()
  val quotes by viewModel.quotes.collectAsStateWithLifecycle()
  val selectedQuote by viewModel.selectedQuote.collectAsStateWithLifecycle()
  val currentQuote by viewModel.currentQuote.collectAsStateWithLifecycle()
  val countdown by viewModel.countdown.collectAsStateWithLifecycle()
  val busy by viewModel.busy.collectAsStateWithLifecycle()
  val info by viewModel.deviceInfo.collectAsStateWithLifecycle()
  val hmEventDate by viewModel.hmEventDate.collectAsStateWithLifecycle()
  val hmEventTitle by viewModel.hmEventTitle.collectAsStateWithLifecycle()
  val hmNoteDraft by viewModel.hmNoteDraft.collectAsStateWithLifecycle()

  val ready = connection == ConnectionState.READY
  val isHmClock = info == null || info?.protocol == ProtocolType.HMCLOCK
  var newTodo by remember { mutableStateOf("") }
  var newQuote by remember { mutableStateOf("") }
  var eventDate by remember { mutableStateOf(hmEventDate.toString()) }
  var drafts by remember {
    mutableStateOf(List(DateMark.MAX_ROWS) { DateMarkDraft() })
  }
  var countdownDate by remember { mutableStateOf(countdown.date.toString()) }

  LaunchedEffect(marks) {
    drafts = List(DateMark.MAX_ROWS) { index ->
      val mark = marks.getOrNull(index)
      DateMarkDraft(
        date = mark?.let { "%04d-%02d-%02d".format(it.year, it.month, it.day) } ?: "",
        text = mark?.text ?: "",
      )
    }
  }
  LaunchedEffect(countdown.date) {
    countdownDate = countdown.date.toString()
  }
  LaunchedEffect(hmEventDate) {
    eventDate = hmEventDate.toString()
  }

  LazyColumn(
    modifier = modifier
      .fillMaxSize()
      .imePadding(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    if (isHmClock) {
      item {
        val titleBytes = hmEventTitle.toByteArray(Charsets.UTF_8).size
        SectionCard(
          title = "Sự kiện đếm ngược (Mặt 3)",
          subtitle = "Hiển thị tên sự kiện và số ngày còn lại trên mặt Sự kiện & Thú cưng.",
          icon = Icons.Rounded.Event,
        ) {
          OutlinedTextField(
            value = eventDate,
            onValueChange = { eventDate = it },
            label = { Text("Ngày diễn ra (yyyy-MM-dd)") },
            placeholder = { Text("2026-12-31") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            listOf(
              "+7 ngày" to LocalDate.now().plusDays(7),
              "+30 ngày" to LocalDate.now().plusDays(30),
              "+100 ngày" to LocalDate.now().plusDays(100),
            ).forEach { (label, date) ->
              SelectablePillButton(
                label = label,
                selected = eventDate.trim() == date.toString(),
                onClick = { eventDate = date.toString() },
                showCheck = false,
                modifier = Modifier.weight(1f),
              )
            }
          }
          OutlinedTextField(
            value = hmEventTitle,
            onValueChange = viewModel::updateHmEventTitle,
            label = { Text("Tiêu đề sự kiện") },
            supportingText = { Text("$titleBytes / 39 byte UTF-8") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          AppPrimaryButton(
            text = "Gửi sự kiện lên đồng hồ",
            onClick = {
              try {
                viewModel.updateHmEventDate(LocalDate.parse(eventDate.trim()))
                viewModel.sendHmClockEvent()
              } catch (_: DateTimeParseException) {
                viewModel.setStatusMessage("Vui lòng nhập ngày đúng định dạng yyyy-MM-dd")
              }
            },
            enabled = ready && !busy,
            icon = Icons.AutoMirrored.Rounded.Send,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }

      item {
        val noteBytes = hmNoteDraft.toByteArray(Charsets.UTF_8).size
        SectionCard(
          title = "Ghi chú nhanh (Mặt 3 & Mặt 6)",
          subtitle = "Gửi ghi chú tiếng Việt vào bộ nhớ 96 byte của đồng hồ.",
          icon = Icons.Rounded.StickyNote2,
        ) {
          OutlinedTextField(
            value = hmNoteDraft,
            onValueChange = viewModel::updateHmNoteDraft,
            label = { Text("Nội dung ghi chú") },
            supportingText = { Text("$noteBytes / 96 byte UTF-8") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth(),
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            AppPrimaryButton(
              text = "Thêm ghi chú",
              onClick = viewModel::appendHmClockNote,
              enabled = ready && !busy && hmNoteDraft.isNotBlank(),
              icon = Icons.AutoMirrored.Rounded.Send,
              modifier = Modifier.weight(1f),
            )
            AppOutlinedButton(
              text = "Xóa hết",
              onClick = viewModel::clearHmClockNote,
              enabled = ready && !busy,
              icon = Icons.Rounded.Delete,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    } else {
      // Legacy nRF52 Planner features
      item {
        SectionCard(
          title = "Danh sách việc cần làm",
          subtitle = "Tối đa 8 dòng lưu trên đồng hồ nRF52.",
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Hiển thị danh sách")
            Switch(checked = todos.enabled, onCheckedChange = viewModel::setTodosEnabled)
          }
          OutlinedTextField(
            value = todos.title,
            onValueChange = viewModel::setTodoTitle,
            label = { Text("Tiêu đề danh sách") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          todos.rows.forEachIndexed { index, row ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Checkbox(checked = row.done, onCheckedChange = { viewModel.toggleTodo(index) })
              Text(text = row.text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
              FilterChip(
                selected = row.red,
                onClick = { viewModel.toggleTodoRed(index) },
                label = { Text("Đỏ") },
              )
              IconButton(onClick = { viewModel.removeTodo(index) }) {
                Icon(Icons.Rounded.Delete, contentDescription = "Xóa")
              }
            }
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedTextField(
              value = newTodo,
              onValueChange = { newTodo = it },
              label = { Text("Thêm việc mới") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            IconButton(
              onClick = {
                viewModel.addTodo(newTodo)
                newTodo = ""
              },
            ) {
              Icon(Icons.Rounded.Add, contentDescription = "Thêm")
            }
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            AppPrimaryButton("Lưu", onClick = viewModel::saveTodos, enabled = ready && !busy, modifier = Modifier.weight(1f))
            AppTonalButton("Đọc", onClick = viewModel::loadTodos, enabled = ready && !busy, modifier = Modifier.weight(1f))
          }
        }
      }

      item {
        SectionCard(title = "Đánh dấu ngày (DMK1)") {
          drafts.forEachIndexed { index, draft ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text("Mốc ${index + 1}", style = MaterialTheme.typography.labelLarge)
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                  value = draft.date,
                  onValueChange = { v -> drafts = drafts.toMutableList().also { it[index] = draft.copy(date = v) } },
                  label = { Text("Ngày") },
                  placeholder = { Text("2026-12-25") },
                  singleLine = true,
                  modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                  value = draft.text,
                  onValueChange = { v -> drafts = drafts.toMutableList().also { it[index] = draft.copy(text = v) } },
                  label = { Text("Nhãn") },
                  singleLine = true,
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            AppPrimaryButton(
              text = "Lưu",
              onClick = {
                try {
                  drafts.forEachIndexed { index, draft ->
                    val mark = if (draft.date.isBlank()) null else {
                      val date = LocalDate.parse(draft.date.trim())
                      DateMark(date.year, date.monthValue, date.dayOfMonth, draft.text)
                    }
                    viewModel.updateDateMark(index, mark)
                  }
                  viewModel.saveDateMarks()
                } catch (_: DateTimeParseException) {
                  viewModel.setStatusMessage("Nhập ngày đúng định dạng yyyy-MM-dd")
                } catch (e: IllegalArgumentException) {
                  viewModel.setStatusMessage(e.message ?: "Mốc ngày không hợp lệ")
                }
              },
              enabled = ready && !busy,
              modifier = Modifier.weight(1f),
            )
            AppTonalButton("Đọc", onClick = viewModel::loadDateMarks, enabled = ready && !busy, modifier = Modifier.weight(1f))
          }
        }
      }

      item {
        SectionCard(title = "Câu nói mỗi ngày") {
          quotes.forEachIndexed { index, quote ->
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
              RadioButton(selected = selectedQuote == index, onClick = { viewModel.selectQuote(index) })
              Text(text = quote, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
              IconButton(onClick = { viewModel.removeQuote(index) }) {
                Icon(Icons.Rounded.Delete, contentDescription = "Xóa")
              }
            }
          }
          currentQuote?.let { InfoRow("Trên đồng hồ", it) }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
              value = newQuote,
              onValueChange = { newQuote = it },
              label = { Text("Thêm câu nói") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            IconButton(
              onClick = {
                viewModel.addQuote(newQuote)
                newQuote = ""
              },
            ) { Icon(Icons.Rounded.Add, contentDescription = "Thêm") }
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            AppPrimaryButton("Gửi", onClick = viewModel::sendQuoteToClock, enabled = ready && !busy, modifier = Modifier.weight(1f))
            AppOutlinedButton("Đọc", onClick = viewModel::readQuoteFromClock, enabled = ready && !busy, modifier = Modifier.weight(1f))
          }
        }
      }

      item {
        SectionCard(title = "Đếm ngược ngày") {
          OutlinedTextField(
            value = countdownDate,
            onValueChange = { countdownDate = it },
            label = { Text("Ngày đích") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = countdown.label,
            onValueChange = viewModel::updateCountdownLabel,
            label = { Text("Nhãn (tối đa 16 ASCII)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            AppPrimaryButton(
              text = "Bắt đầu",
              onClick = {
                try {
                  viewModel.updateCountdownDate(LocalDate.parse(countdownDate.trim()))
                  viewModel.startCountdown()
                } catch (_: DateTimeParseException) {
                  viewModel.setStatusMessage("Nhập ngày đúng định dạng yyyy-MM-dd")
                }
              },
              enabled = ready && !busy,
              modifier = Modifier.weight(1f),
            )
            AppOutlinedButton("Dừng", onClick = viewModel::stopCountdown, enabled = ready && !busy, modifier = Modifier.weight(1f))
          }
          Text(
            text = "${countdown.date} · \"${countdown.label}\"",
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}
