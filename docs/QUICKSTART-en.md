# SystemPulse 1.3.1 for Windows x64

## Updating

1. Close SystemPulse, including the tray icon. Make a copy of the portable folder containing SystemPulse.exe, app and runtime.
2. Extract **all** of SystemPulse-1.3.1-Update.zip into that copy and replace matching files. Keep the existing runtime and app\lib folders. The update supports the two original portable releases and versions 1.1.0, 1.1.1, 1.2.0 and 1.3.0.
3. Launch SystemPulse.exe from the updated folder. Check the version in the window title. This build is unsigned.

For a new installation, extract the complete Windows-x64 archive to a separate folder. Open SystemPulse.exe from the extracted folder.

## Access to sensors

If your CPU temperature only appears with elevated access, exit the app and right-click a trusted copy of **SystemPulse.exe**. Choose **Run as administrator**. Verify the privilege level in **About** and check **Sensors** before starting a test. A different Windows account has its own settings and history. The optional PawnIO driver is never installed automatically.

## Temperature report

Open **Reports** and select a run. The sensor table lists the minimum, average and maximum in °C. **CPU temperature** and **GPU temperature** now follow the selected language even when opening earlier results. Export a fresh PDF, HTML or CSV file to use the new captions. JSON retains stable sensor keys.

## Switching language

In **Настройки → Язык**, choose **English**. This changes the interface and saves the language immediately. Use **Save** for other settings. Past event log entries retain the language used when they were recorded.

## Processes

Search by name or PID, then click a column heading to sort. Apps filters for processes with visible top-level windows. Active filters for measured I/O or at least 0.1% CPU usage. Pause freezes the view while monitoring continues. Refresh requests another sample.

The charts show system CPU, memory, disk reads and disk writes. When disk counters are unavailable, the last two charts switch to process and thread counts. The table shows each process's CPU share across all logical processors, resident memory and I/O rates. Process I/O includes transfers to other devices, so totals can differ from disk charts. A dash means a counter is unavailable or still needs a second sample.

Double-click a row or press Enter to inspect parent PID, start time, threads, uptime and total bytes transferred. Ctrl+C copies details. The folder button opens the program's directory when accessible. Switch to and Close window apply to eligible windows owned by your account. Closing requires confirmation, and an app may ask you to save. The action never forcibly kills a process. The selection clears if the process exits or Windows reuses its PID.

## Stress tests

Save your work, check cooling and verify the temperature limits against your hardware specifications. Start with a short, supervised run. If a temperature is unavailable, the corresponding thermal stop cannot work. The optional PawnIO driver installer is bundled in app\sensors\driver for hardware that requires it. SystemPulse never installs it automatically.

A mini-report appears above the charts when a run ends. You can reopen it in Reports and export it as PDF, HTML, CSV or JSON. The peak and limit are shown in °C. Peaks are calculated from all monitored readings, including those between report samples.

- **Stable in this test** means the interval finished with no detected errors and all required monitored temperatures stayed more than 5 °C below their limits.
- **Close to a temperature limit** means at least one monitored peak was within 5 °C of its threshold.
- **Checks passed with limited data** means the workload finished without verification errors, but at least one required temperature was unavailable during part or all of the run.
- A temperature stop, storage warning or verification mismatch needs investigation. The report suggests what to check next.
- **Inconclusive** covers short or interrupted runs, unavailable resources and sensor or worker timeouts.

A single successful interval cannot certify overall computer health. For a useful comparison, repeat the same workload with the same duration, settings and cooling conditions.
