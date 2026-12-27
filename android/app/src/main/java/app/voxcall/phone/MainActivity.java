package app.voxcall.phone;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.telecom.TelecomManager;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.EnumMap;
import org.json.JSONArray;
import org.json.JSONObject;
import static app.voxcall.phone.Ui.*;

@SuppressWarnings("deprecation")
public final class MainActivity extends Activity {
    private static final int REQUEST_PHONE_APP = 11, REQUEST_ACCESS = 12;
    private final Vox app = Vox.app;
    private Ui ui;
    private VoiceSetup voiceSetup;
    private int tab;
    private String number = "";
    private EditText numberField;
    private final Runnable update = () -> { if (tab == 0) render(); };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ui = new Ui(this);
        if (saved != null) {
            tab = saved.getInt("tab");
            number = saved.getString("number","");
        } else handle(getIntent());
    }
    private void handle(Intent intent) {
        Uri uri = intent.getData();
        boolean tel = uri != null && "tel".equalsIgnoreCase(uri.getScheme());
        if (uri != null && !tel) return;
        if (!Intent.ACTION_DIAL.equals(intent.getAction()) && !(tel && Intent.ACTION_VIEW.equals(intent.getAction()))) return;
        // External links only prefill the dial pad. Placing a call always takes a tap.
        tab = 1;
        number = uri == null ? "" : uri.getSchemeSpecificPart();
        if (number == null || !number.matches("[+0-9*#(), .;-]{1,128}")) number = "";
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handle(intent);
        numberField = null;
        render();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("tab",tab);
        state.putString("number",numberField == null ? number : numberField.getText().toString());
    }
    @Override protected void onResume() {
        super.onResume();
        app.observers.add(update);
        if (app.enabled() && !app.ready()) app.disable();
        render();
    }
    @Override protected void onPause() {
        app.observers.remove(update);
        app.stopPractice();
        if (voiceSetup != null) voiceSetup.close();
        super.onPause();
    }
    private void open(int next) {
        tab = next;
        render();
        ui.scroll.scrollTo(0,0);
    }
    private void render() {
        if (numberField != null) number = numberField.getText().toString();
        numberField = null;
        ui.body.removeAllViews();
        if (ui.footer != null) ui.layout.removeView(ui.footer);
        ui.footer = ui.row();
        ui.footer.setBackgroundColor(WHITE);
        ui.footer.setPadding(ui.dp(4),ui.dp(6),ui.dp(4),ui.dp(6));
        String[] labels = {"Assistant","Dial pad","Recents","Settings"};
        for (int i=0;i<labels.length;i++) {
            final int item = i;
            Button b = ui.button(labels[i],tab==i ? MINT : 0,tab==i ? GREEN : MUTED,() -> open(item));
            b.setTextSize(13);
            b.setPadding(0,ui.dp(8),0,ui.dp(8));
            b.setSelected(tab == i);
            ui.flex(ui.footer,b,0);
        }
        ui.add(ui.layout,ui.footer,0);
        if (app.phone != null && app.phone.focus != null)
            ui.add(ui.body,ui.primary("Return to call",() -> startActivity(new Intent(this,CallActivity.class))),4);
        if (tab == 0) home();
        if (tab == 1) dial();
        if (tab == 2) history();
        if (tab == 3) settings();
    }

    private void home() {
        LinearLayout header = ui.row();
        android.widget.ImageView brand = new android.widget.ImageView(this);
        brand.setImageResource(R.drawable.brand);
        header.addView(brand,ui.dp(34),ui.dp(34));
        ui.flex(header,ui.text("VoxCall",23,INK,true),10);
        boolean on = app.enabled();
        Switch sw = ui.toggle(on ? "Assistant on" : app.starting ? "Starting" : "Assistant off",on,enabled -> {
            if (!enabled) app.disable();
            else if (app.ready()) app.enable();
            else { render(); setup(); }
        });
        sw.setEnabled(!app.starting);
        header.addView(sw);
        ui.add(ui.body,header,0);
        LinearLayout stage = ui.card(DARK);
        ui.art(stage,"");
        boolean dialer = app.dialer();
        boolean ready = dialer && app.ready();
        ui.center(stage,!dialer ? "Set up your Phone app" : on ? "Ready for calls" : "Voice assistant is off",23,WHITE,true);
        String info = app.problem.isEmpty() ? "Turn on voice answering and caller announcements." : app.problem;
        if (!dialer) info = "Choose VoxCall as your default Phone app. It will show incoming and ongoing calls even with the assistant off.";
        else if (!ready) info = "Allow microphone access and notifications, then turn on the assistant.";
        else if (on) info = app.phone != null && app.phone.focus != null ? app.phone.voiceStatus() : app.voice.status;
        ui.center(stage,info,14,HINT,false);
        if (!dialer) ui.add(stage,ui.primary("Choose Phone app",this::choosePhone),14);

        boolean needsAccess = app.access == null && app.prefs.getBoolean("during",true);
        boolean needsPermissions = !ready || !app.granted(Manifest.permission.READ_CONTACTS)
                || !app.granted(Manifest.permission.CALL_PHONE);
        if (!dialer) {
            LinearLayout box = ui.card(WHITE);
            ui.add(box,ui.text("Can’t see the chooser?",19,INK,true),2);
            ui.add(box,ui.text("Open Default apps → Phone app → VoxCall. You can also switch back here. Allowing notifications alone won’t connect calls.",14,MUTED,false),4);
            ui.add(box,ui.plain("Open Default apps",this::defaultApps),9);
        } else if (needsPermissions || needsAccess || !hasFullscreen()) {
            LinearLayout box = ui.card(WHITE);
            ui.add(box,ui.text("VoxCall is your Phone app",18,INK,true),2);
            if (needsPermissions) permissions(box);
            if (needsAccess) {
                ui.add(box,ui.text("If voice commands stop after you answer, optional hands-free access may help. Call buttons stay available.",14,MUTED,false),7);
                ui.add(box,ui.plain("Hands-free access",this::explainAccess),9);
            }
            if (!hasFullscreen()) ui.add(box,ui.plain("Allow lock-screen calls",this::fullscreen),9);
        }
        LinearLayout commands = ui.card(WHITE);
        LinearLayout row = ui.row();
        ui.flex(row,ui.text("Voice commands",19,INK,true),0);
        row.addView(ui.button("Edit",0,GREEN,this::editCommands));
        ui.add(commands,row,0);
        languageControls(commands);
        EnumMap<Command,String> current = app.phrases();
        for (Command c : Command.values()) {
            String phrase = current.get(c);
            if (c == Command.DECLINE && app.defaultDecline()) phrase = "decline” or “" + phrase;
            String prefix = app.prefix();
            if ((c.phases & Command.RINGING) == 0 && !prefix.isEmpty()) phrase = prefix + " " + phrase;
            String suffix = c == Command.ANSWER && !app.code().isEmpty() ? " + code" : "";
            LinearLayout line = ui.row();
            ui.flex(line,ui.text(c.label,14,MUTED,false),0);
            TextView value = ui.text("“" + phrase + "”" + suffix,15,INK,true);
            value.setGravity(Gravity.END);
            ui.flex(line,value,4);
            ui.add(commands,line,6);
        }
        ui.add(commands,ui.text("Decline also ends a connected or held call."
                + (app.prefix().isEmpty() ? "" : " During calls, say “" + app.prefix() + "” before it."),13,MUTED,false),12);
    }

    private void languageControls(LinearLayout box) {
        ui.add(box,ui.plain("Language  ·  " + app.language().label,this::languagePicker),6);
        if (app.language() != VoiceLanguage.ENGLISH) {
            String mode = VoiceSamples.taughtOnly() ? "Only phrases you taught are active. Tap below to teach more."
                    : AndroidSpeech.available() ? "Check your phone’s offline language pack or teach your own phrases."
                    : "Teach each phrase you want to use. This phone has no compatible offline speech service.";
            ui.add(box,ui.text(mode,14,MUTED,false),8);
        }
        ui.add(box,ui.button(app.language() == VoiceLanguage.ENGLISH ? "Test voice & announcements"
                : "Check voice & teach phrases",PAPER,GREEN,this::checkVoice),7);
    }

    private void checkVoice() {
        if (app.phone != null && !app.phone.calls.isEmpty()) { app.message("Test voice after the call."); return; }
        if (voiceSetup != null) voiceSetup.close();
        voiceSetup = new VoiceSetup(ui,this::render);
        voiceSetup.show();
    }

    private void languagePicker() {
        VoiceLanguage[] choices = VoiceLanguage.values();
        String[] labels = new String[choices.length];
        for (int i=0;i<choices.length;i++) labels[i] = choices[i].label;
        new AlertDialog.Builder(this).setTitle("Voice language")
                .setSingleChoiceItems(labels,app.language().ordinal(),(dialog,index) -> {
                    dialog.dismiss();
                    app.prefs.edit().putString("language",choices[index].tag).apply();
                    app.refresh();
                    render();
                    checkVoice();
                }).setNegativeButton("Cancel",null).show();
    }

    private boolean hasFullscreen() {
        return Build.VERSION.SDK_INT < 34 || getSystemService(NotificationManager.class).canUseFullScreenIntent();
    }
    private void fullscreen() {
        if (Build.VERSION.SDK_INT >= 34) openSystem(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,Uri.parse("package:"+getPackageName())));
    }
    private void openSystem(Intent i) {
        try { startActivity(i); }
        catch (RuntimeException unavailable) { app.message("Open Android Settings to change this permission."); }
    }
    private void defaultApps() {
        openSystem(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
    }
    private void appInfo() {
        openSystem(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));
    }
    private void choosePhone() {
        if (app.dialer()) { defaultApps(); return; }
        RoleManager role = getSystemService(RoleManager.class);
        if (role != null && role.isRoleAvailable(RoleManager.ROLE_DIALER)) {
            try {
                startActivityForResult(role.createRequestRoleIntent(RoleManager.ROLE_DIALER),REQUEST_PHONE_APP);
                return;
            } catch (android.content.ActivityNotFoundException | SecurityException ignored) {
                // Some devices expose the default app list without a role request activity.
            }
        }
        new AlertDialog.Builder(this).setTitle("Phone app chooser unavailable")
                .setMessage("Check Default apps → Phone app. If VoxCall is missing, this device or profile may restrict changing phone apps.")
                .setPositiveButton("Default apps",(d,w) -> defaultApps())
                .setNegativeButton("Close",null).show();
    }
    private void setup() {
        if (!app.dialer()) choosePhone();
        else if (!app.granted(Manifest.permission.RECORD_AUDIO)) requestAccess(Manifest.permission.RECORD_AUDIO);
        else if (!app.notifications()) notificationAccess();
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request != REQUEST_PHONE_APP) return;
        // The role can grant permissions itself. Refresh actual grants before prompting for anything else.
        if (!app.dialer()) app.message("Phone app unchanged. Check Default apps → Phone app.");
        render();
    }
    private void permissions(LinearLayout box) {
        ui.add(box,ui.text("Android may grant access when you choose your Phone app.",14,MUTED,false),5);
        permissionRow(box,"Microphone",app.granted(Manifest.permission.RECORD_AUDIO),() -> requestAccess(Manifest.permission.RECORD_AUDIO));
        permissionRow(box,"Notifications",app.notifications(),this::notificationAccess);
        permissionRow(box,"Outgoing calls",app.granted(Manifest.permission.CALL_PHONE),() -> requestAccess(Manifest.permission.CALL_PHONE));
        permissionRow(box,"Contacts (optional)",app.granted(Manifest.permission.READ_CONTACTS),() -> requestAccess(Manifest.permission.READ_CONTACTS));
    }
    private void permissionRow(LinearLayout box,String title,boolean allowed,Runnable request) {
        LinearLayout line = ui.row();
        ui.flex(line,ui.text(title,14,INK,false),0);
        if (allowed) line.addView(ui.text("Allowed",14,GREEN,true));
        else {
            Button allow = ui.plain("Allow",request);
            allow.setContentDescription("Allow " + title);
            line.addView(allow);
        }
        ui.add(box,line,5);
    }
    private void notificationSettings() {
        openSystem(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
    }
    private void notificationAccess() {
        if (Build.VERSION.SDK_INT >= 33 && !app.granted(Manifest.permission.POST_NOTIFICATIONS))
            requestAccess(Manifest.permission.POST_NOTIFICATIONS);
        else notificationSettings();
    }
    private void requestAccess(String permission) {
        if (!app.dialer()) { choosePhone(); return; }
        requestPermissions(new String[]{permission},REQUEST_ACCESS);
    }
    @Override public void onRequestPermissionsResult(int request,String[] names,int[] results) {
        super.onRequestPermissionsResult(request,names,results);
        if (request != REQUEST_ACCESS) return;
        render();
        if (names.length == 0 || app.granted(names[0]) || shouldShowRequestPermissionRationale(names[0])) return;
        boolean notifications = Manifest.permission.POST_NOTIFICATIONS.equals(names[0]);
        new AlertDialog.Builder(this).setTitle("Access is off")
                .setMessage(notifications ? "You can enable call alerts in VoxCall’s notification settings."
                        : "To change this later, open VoxCall’s app info and tap Permissions.")
                .setPositiveButton("Settings",(d,w) -> { if (notifications) notificationSettings(); else appInfo(); })
                .setNegativeButton("Close",null).show();
    }
    private void explainAccess() {
        new AlertDialog.Builder(this).setTitle("Touch-free call controls")
            .setMessage("For people who cannot tap the screen, this optional service can help share the microphone during calls. With the assistant on, commands are processed locally. No audio is saved. The service cannot read your screen or tap apps. Nearby voices and a caller on speaker can trigger commands.\n\nIn Accessibility, find “" + getString(R.string.access_label) + "” under installed or downloaded apps. Review the system prompt. In VoxCall Settings, keep “Listen during active calls” on.\n\nSome phones still block the microphone during calls or while muted. Use the call buttons if needed.")
            .setPositiveButton("Open accessibility",(d,w) -> openSystem(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
            .setNegativeButton("Not now",null).show();
    }

    private void dial() {
        ui.title("Dial pad");
        LinearLayout box = ui.card(WHITE);
        final EditText field = ui.input(number,"Phone number");
        numberField = field;
        field.setInputType(InputType.TYPE_CLASS_PHONE);
        field.setTextSize(23);
        field.setGravity(Gravity.CENTER);
        field.setSelection(field.length());
        ui.add(box,field,5);
        ui.keypad(box,c -> field.getText().insert(Math.max(0,field.getSelectionStart()),String.valueOf(c)));
        LinearLayout row = ui.row();
        ui.flex(row,ui.plain("Delete",() -> {
            int p = field.getSelectionStart();
            if (p > 0) field.getText().delete(p-1,p);
        }),0);
        ui.flex(row,ui.primary("Call",() -> {
            String value = field.getText().toString().trim();
            if (!value.matches("[+0-9*#(), .;-]+")) { field.setError("Enter a phone number"); return; }
            if (!app.dialer()) { setup(); return; }
            if (!app.granted(Manifest.permission.CALL_PHONE)) { requestAccess(Manifest.permission.CALL_PHONE); return; }
            try { getSystemService(TelecomManager.class).placeCall(Uri.fromParts("tel",value,null),new Bundle()); }
            catch (RuntimeException e) { app.message("Android could not place this call."); }
        }),10);
        ui.add(box,row,14);
        ui.center(box,"Press and hold 0 for +",13,MUTED,false);
    }

    private void history() {
        ui.title("Recent calls");
        LinearLayout box = ui.card(WHITE);
        JSONArray records = Recents.read();
        if (records.length() == 0) ui.center(box,"No calls in VoxCall yet.",15,MUTED,false);
        for (int i=0;i<records.length();i++) {
            JSONObject item = records.optJSONObject(i);
            if (item == null) continue;
            String num = item.optString("number");
            String when = DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(new Date(item.optLong("time")));
            LinearLayout line = ui.row(), info = ui.column();
            ui.add(info,ui.text(item.optString("title"),16,INK,true),0);
            ui.add(info,ui.text(item.optString("type")+" · "+when,12,MUTED,false),0);
            ui.flex(line,info,0);
            if (!num.isEmpty()) line.addView(ui.plain("Dial",() -> { number = num; open(1); }));
            ui.add(box,line,10);
        }
        if (records.length() > 0) ui.add(box,ui.button("Clear recents",PAPER,RED,() ->
            new AlertDialog.Builder(this).setMessage("Remove all calls from VoxCall history?")
                .setPositiveButton("Clear",(d,w) -> { app.prefs.edit().remove("history").apply(); render(); })
                .setNegativeButton("Cancel",null).show()),16);
    }

    private void settings() {
        ui.title("Settings");
        LinearLayout speech = ui.card(WHITE);
        ui.add(speech,ui.text("Voice & announcements",19,INK,true),4);
        languageControls(speech);
        LinearLayout box = ui.card(WHITE);
        ui.add(box,ui.text("Hands-free calling",19,INK,true),4);
        option(box,"announce","Announce incoming caller");
        option(box,"speaker","Start answered calls on speaker");
        option(box,"during","Listen during active calls");
        option(box,"historyOn","Keep the last 50 calls");
        ui.add(box,ui.primary("Edit commands and code",this::editCommands),10);
        ui.add(box,ui.text("The recognition model runs on your phone. Nearby voices can activate commands. For privacy, add a prefix and avoid reusing a PIN.",14,MUTED,false),10);
        LinearLayout system = ui.card(WHITE);
        ui.add(system,ui.text("Android settings",19,INK,true),2);
        boolean dialer = app.dialer();
        ui.add(system,ui.text(dialer ? "Default Phone app · VoxCall" : "Choose VoxCall to handle incoming and ongoing calls.",14,dialer ? GREEN : MUTED,false),6);
        ui.add(system,ui.plain("Choose Phone app",this::choosePhone),8);
        if (dialer) permissions(system);
        else ui.add(system,ui.plain("Open Default apps",this::defaultApps),8);
        ui.add(system,ui.plain(app.access == null ? "Hands-free access" : "Hands-free access · On",this::explainAccess),10);
        ui.add(system,ui.plain("App permissions",this::appInfo),8);
        if (Build.VERSION.SDK_INT >= 34) ui.add(system,ui.plain("Lock-screen calls",this::fullscreen),8);
        ui.center(ui.body,"VoxCall 1.1  ·  On-device speech",12,MUTED,false);
    }

    private void option(LinearLayout box,String key,String name) {
        ui.add(box,ui.toggle(name,app.prefs.getBoolean(key,true),on -> {
            app.prefs.edit().putBoolean(key,on).apply();
            app.refresh();
        }),5);
    }

    private EditText phraseField(LinearLayout form,String label,String value,String hint) {
        ui.add(form,ui.text(label,14,INK,true),10);
        EditText field = ui.input(value,hint);
        field.setContentDescription(label);
        ui.add(form,field,4);
        return field;
    }
    private void editCommands() {
        android.widget.ScrollView scroller = new android.widget.ScrollView(this);
        LinearLayout form = ui.column();
        form.setPadding(ui.dp(22),0,ui.dp(22),ui.dp(12));
        scroller.addView(form);
        VoiceLanguage lang = app.language();
        EnumMap<Command,String> current = app.phrases();
        ui.add(form,ui.text("Use distinct " + lang.name + " phrases. Speak digits one at a time. Decline also ends a connected call."
                + (lang == VoiceLanguage.ENGLISH ? "" : " Teach changed phrases again if you use voice samples."),14,MUTED,false),10);
        EnumMap<Command,EditText> fields = new EnumMap<>(Command.class);
        for (Command c : Command.values()) {
            if (c == Command.ANSWER || c == Command.SPEAKER)
                ui.add(form,ui.text(c == Command.ANSWER ? "Incoming" : "During calls",18,GREEN,true),14);
            fields.put(c,phraseField(form,c.label,current.get(c),lang.phrase(c)));
        }
        EditText prefix = phraseField(form,"In-call prefix",app.prefix(),"Optional");
        EditText code = phraseField(form,"Spoken code after answer",app.code(),"Optional");
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Voice commands").setView(scroller)
                .setNegativeButton("Cancel",null).setPositiveButton("Save",null).setNeutralButton("Defaults",null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            for (Command c : fields.keySet()) fields.get(c).setText(lang.phrase(c));
            prefix.setText("");
            code.setText("");
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            ArrayList<EditText> inputs = new ArrayList<>(fields.values());
            inputs.add(prefix);
            inputs.add(code);
            for (EditText field : inputs) {
                String raw = field.getText().toString().trim();
                if (!Command.valid(raw,lang)) {
                    field.setError("Use " + lang.name + " words or digits");
                    field.requestFocus();
                    return;
                }
            }
            EnumMap<Command,String> phrases = new EnumMap<>(Command.class);
            String before = prefix.getText().toString().trim(), after = code.getText().toString().trim();
            for (Command c : fields.keySet()) phrases.put(c,fields.get(c).getText().toString().trim());
            try {
                for (int phase : new int[]{Command.RINGING, Command.ACTIVE, Command.HELD}) Command.grammar(phrases,before,after,phase,lang);
            } catch (IllegalArgumentException e) { app.message(e.getMessage()); return; }
            VoiceSamples.invalidate(phrases,before,after);
            SharedPreferences.Editor edit = app.prefs.edit().putString(lang.key("code"),after).putString(lang.key("prefix"),before);
            for (Command c : fields.keySet()) edit.putString(lang.key(c.name()),phrases.get(c));
            edit.apply();
            dialog.dismiss();
            app.refresh();
            render();
            app.message("Commands saved");
        });
    }
}
