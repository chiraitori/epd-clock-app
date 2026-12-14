package com.epdclock.m3

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.epdclock.m3.ui.ClockViewModel
import com.epdclock.m3.ui.EPDClockApp

@Composable
fun MainNavigation(viewModel: ClockViewModel = viewModel()) {
  EPDClockApp(viewModel = viewModel)
}
