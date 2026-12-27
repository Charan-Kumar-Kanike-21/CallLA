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
    private final Vox app = Vox.app;
    private Ui ui;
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
        if (Intent.ACTION_DIAL.equals(intent.getAction())) {
            tab = 1;
            Uri uri = intent.getData();
            number = uri == null ? "" : uri.getSchemeSpecificPart();
        }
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
        ui.center(stage,on ? "Ready for calls" : "Voice assistant is off",23,WHITE,true);
        String info = app.problem.isEmpty() ? "Turn on voice answering and caller announcements." : app.problem;
        if (on) info = app.phone != null && app.phone.focus != null ? app.phone.voiceStatus() : app.voice.status;
        ui.center(stage,info,14,HINT,false);
        if (!app.ready()) ui.add(stage,ui.primary("Set up calling",this::setup),14);

        if (!app.ready() || !app.granted(Manifest.permission.READ_CONTACTS)
                || !app.granted(Manifest.permission.CALL_PHONE) || app.access == null || !hasFullscreen()) {
            LinearLayout box = ui.card(WHITE);
            ui.add(box,ui.text("Phone setup",19,INK,true),2);
            if (!app.dialer()) {
                ui.add(box,ui.text("VoxCall must be your default Phone app to show and answer real calls.",14,MUTED,false),3);
            } else if (!app.ready()) {
                ui.add(box,ui.text("Allow the microphone and call notifications, then turn on the assistant.",14,MUTED,false),4);
            }
            if (app.dialer() && (!app.granted(Manifest.permission.READ_CONTACTS) || !app.granted(Manifest.permission.CALL_PHONE))) {
                ui.add(box,ui.plain("Allow contacts and dialing",this::permissions),10);
            }
            if (app.access == null) {
                ui.add(box,ui.text("For voice commands after you answer, enable hands-free access. Call buttons work without it.",14,MUTED,false),7);
                ui.add(box,ui.plain("Hands-free access",this::explainAccess),9);
            }
            if (!hasFullscreen()) ui.add(box,ui.plain("Allow lock-screen calls",this::fullscreen),9);
        }
        LinearLayout commands = ui.card(WHITE);
        LinearLayout row = ui.row();
        ui.flex(row,ui.text("Voice commands",19,INK,true),0);
        row.addView(ui.button("Edit",0,GREEN,this::editCommands));
        ui.add(commands,row,0);
        for (Command c : Command.values()) {
            String phrase = app.prefs.getString(c.name(),c.phrase);
            String prefix = app.prefs.getString("prefix","");
            if (c.phases != Command.RINGING && !prefix.isEmpty()) phrase = prefix + " " + phrase;
            String suffix = c == Command.ANSWER && !app.prefs.getString("code","").isEmpty() ? " + code" : "";
            LinearLayout line = ui.row();
            ui.flex(line,ui.text(c.label,14,MUTED,false),0);
            TextView value = ui.text("“" + phrase + "”" + suffix,15,INK,true);
            value.setGravity(Gravity.END);
            ui.flex(line,value,4);
            ui.add(commands,line,6);
        }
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
    private void setup() {
        RoleManager role = getSystemService(RoleManager.class);
        if (!role.isRoleAvailable(RoleManager.ROLE_DIALER)) {
            app.message("This device doesn’t support a default phone app.");
        } else if (!app.dialer()) {
            new AlertDialog.Builder(this).setTitle("Use VoxCall for calls?")
                    .setMessage("Android will show VoxCall for incoming and ongoing calls. You can switch back under Settings → Default apps → Phone app. The assistant can stay off while you use the dialer.")
                    .setPositiveButton("Choose phone app",(d,w) -> startActivityForResult(role.createRequestRoleIntent(RoleManager.ROLE_DIALER),11))
                    .setNegativeButton("Cancel",null).show();
        } else if (!app.notifications() && (Build.VERSION.SDK_INT < 33 || app.granted(Manifest.permission.POST_NOTIFICATIONS))) {
            openSystem(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
        } else permissions();
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request == 11 && result == RESULT_OK) permissions();
    }
    private void permissions() {
        ArrayList<String> ask = new ArrayList<>();
        for (String permission : new String[]{Manifest.permission.CALL_PHONE,Manifest.permission.RECORD_AUDIO,Manifest.permission.READ_CONTACTS})
            if (!app.granted(permission)) ask.add(permission);
        if (Build.VERSION.SDK_INT >= 33 && !app.granted(Manifest.permission.POST_NOTIFICATIONS))
            ask.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!ask.isEmpty()) requestPermissions(ask.toArray(new String[0]),12);
    }
    @Override public void onRequestPermissionsResult(int request,String[] names,int[] results) {
        super.onRequestPermissionsResult(request,names,results);
        if (request == 12) render();
    }
    private void explainAccess() {
        new AlertDialog.Builder(this).setTitle("Touch-free call controls")
            .setMessage("For people who cannot reach or tap the screen during a call. Android normally reserves the microphone for the call. This optional service lets VoxCall listen for your commands locally during calls when the assistant is on. It cannot read your screen or tap other apps. No audio is saved. Anyone audible near the phone could trigger commands, including a caller on speaker. Set a distinct command prefix for extra protection.")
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
            if (!app.granted(Manifest.permission.CALL_PHONE)) { permissions(); return; }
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
        ui.add(system,ui.plain("Hands-free access",this::explainAccess),10);
        ui.add(system,ui.plain("Default phone app",() -> openSystem(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))),8);
        ui.add(system,ui.plain("App permissions",() -> openSystem(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())))),8);
        if (Build.VERSION.SDK_INT >= 34) ui.add(system,ui.plain("Lock-screen calls",this::fullscreen),8);
        ui.center(ui.body,"VoxCall 1.0  ·  Offline English recognition by Vosk",12,MUTED,false);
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
        ui.add(form,ui.text("Use distinct English phrases. Speak digits one at a time. A short phrase like “off” works, but is easier to trigger accidentally.",14,MUTED,false),10);
        EnumMap<Command,EditText> fields = new EnumMap<>(Command.class);
        for (Command c : Command.values()) {
            if (c == Command.ANSWER || c == Command.SPEAKER)
                ui.add(form,ui.text(c == Command.ANSWER ? "Incoming" : "During calls",18,GREEN,true),14);
            fields.put(c,phraseField(form,c.label,app.prefs.getString(c.name(),c.phrase),c.phrase));
        }
        EditText prefix = phraseField(form,"In-call prefix",app.prefs.getString("prefix",""),"Optional, e.g. hey phone");
        EditText code = phraseField(form,"Spoken code after answer",app.prefs.getString("code",""),"Optional");
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Voice commands").setView(scroller)
                .setNegativeButton("Cancel",null).setPositiveButton("Save",null).setNeutralButton("Defaults",null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            for (Command c : fields.keySet()) fields.get(c).setText(c.phrase);
            prefix.setText("");
            code.setText("");
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            ArrayList<EditText> inputs = new ArrayList<>(fields.values());
            inputs.add(prefix);
            inputs.add(code);
            for (EditText field : inputs) {
                String raw = field.getText().toString().trim();
                if (!raw.matches("[a-zA-Z0-9' -]*") || !raw.isEmpty() && !raw.matches(".*[A-Za-z0-9].*")) {
                    field.setError("Use English words or digits");
                    field.requestFocus();
                    return;
                }
            }
            EnumMap<Command,String> phrases = new EnumMap<>(Command.class);
            String before = prefix.getText().toString().trim(), after = code.getText().toString().trim();
            for (Command c : fields.keySet()) phrases.put(c,fields.get(c).getText().toString().trim());
            try {
                for (int phase : new int[]{Command.RINGING, Command.ACTIVE, Command.HELD}) Command.grammar(phrases,before,after,phase);
            } catch (IllegalArgumentException e) { app.message(e.getMessage()); return; }
            SharedPreferences.Editor edit = app.prefs.edit().putString("code",after).putString("prefix",before);
            for (Command c : fields.keySet()) edit.putString(c.name(),phrases.get(c));
            edit.apply();
            dialog.dismiss();
            app.refresh();
            app.message("Commands saved");
        });
    }
}
