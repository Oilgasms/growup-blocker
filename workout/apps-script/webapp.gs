/**
 * Workout web app — lets the Grow Up launcher show today's workout on a phone with no browser.
 * Add this as a SECOND file in the SAME Apps Script project as your workout email script
 * (the one with WORKOUT_SHEET_ID / sendTodaysWorkout). It reuses those functions.
 *
 * One-time setup:
 *  1. Deploy > New deployment > gear > Web app. Execute as: Me. Who has access: Anyone. Deploy,
 *     approve the permissions, and copy the Web app URL (it ends in /exec).
 *  2. Project Settings > Script Properties > add WORKOUT_LISTEN_URL with that URL.
 *  3. Run setupWorkoutListen, then open the link it logs to check it.
 *  4. On the Sidephone: Grow Up launcher > APPS > grow up setup > paste that link in "Workout".
 *  If you change the code later: Deploy > Manage deployments > pencil > Version: New version > Deploy.
 */

function doGet(e) {
  var props = PropertiesService.getScriptProperties();
  var p = (e && e.parameter) || {};
  var tok = props.getProperty("WORKOUT_LISTEN_TOKEN");
  if (!tok || p.t !== tok) {
    return HtmlService.createHtmlOutput("This link isn't valid. Use the workout link from setup.");
  }

  var ss = SpreadsheetApp.openById(WORKOUT_SHEET_ID);
  var ssTz = ss.getSpreadsheetTimeZone();
  var key = /^\d{4}-\d{2}-\d{2}$/.test(p.d || "") ? p.d
          : Utilities.formatDate(new Date(), ssTz, "yyyy-MM-dd");

  var sheet = ss.getSheetByName(WORKOUT_TAB);
  var inner = null;
  if (sheet) {
    var values = sheet.getDataRange().getValues();
    workoutFindColumns_(values);
    var days = workoutIndexDays_(values, function (d) { return Utilities.formatDate(d, ssTz, "yyyy-MM-dd"); });
    var row = days[key];
    if (row) {
      var email = workoutBuildEmail_(row, key, ss.getUrl());
      if (email) inner = email.html;
    }
  }
  if (!inner) {
    inner = '<div style="max-width:620px;color:#222;padding:4px 0">' +
            "<h2>Nothing planned</h2><p style=\"color:#666\">No workout for " + key + ".</p></div>";
  }

  // All the way to the left, like a receipt (no centring).
  inner = inner.replace("margin:auto", "margin:0");

  var page = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">" +
    "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
    "<style>html,body{margin:0;background:#fff}body{padding:16px}</style></head><body>" +
    inner + "</body></html>";

  return HtmlService.createHtmlOutput(page)
    .setTitle("Workout " + key)
    .addMetaTag("viewport", "width=device-width, initial-scale=1");
}

/** Run once after deploying the web app and adding WORKOUT_LISTEN_URL (see the header). */
function setupWorkoutListen() {
  var props = PropertiesService.getScriptProperties();
  if (!props.getProperty("WORKOUT_LISTEN_TOKEN")) {
    props.setProperty("WORKOUT_LISTEN_TOKEN", Utilities.getUuid().replace(/-/g, ""));
  }
  var url = props.getProperty("WORKOUT_LISTEN_URL");
  if (!url) {
    Logger.log("Add WORKOUT_LISTEN_URL (the Web app URL ending in /exec) in Project Settings > Script Properties, then run this again.");
    return;
  }
  if (!/\/exec$/.test(url)) Logger.log("Heads up: WORKOUT_LISTEN_URL should end in /exec.");
  var key = Utilities.formatDate(new Date(), Session.getScriptTimeZone(), "yyyy-MM-dd");
  Logger.log("Done. Paste this into the launcher's setup (Workout):\n" +
    url + "?t=" + props.getProperty("WORKOUT_LISTEN_TOKEN"));
  Logger.log("Preview in a browser:\n" +
    url + "?t=" + props.getProperty("WORKOUT_LISTEN_TOKEN") + "&d=" + key);
}
