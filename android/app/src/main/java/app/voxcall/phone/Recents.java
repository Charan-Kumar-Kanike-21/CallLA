package app.voxcall.phone;

import android.telecom.Call;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;

final class Recents {
    static JSONArray read() {
        try { return new JSONArray(Vox.app.prefs.getString("history","[]")); }
        catch (JSONException corrupt) { return new JSONArray(); }
    }

    static void record(PhoneService.Session session) {
        if (!Vox.app.prefs.getBoolean("historyOn",true)) return;
        boolean incoming = session.wasRinging || session.call.getDetails().getCallDirection() == Call.Details.DIRECTION_INCOMING;
        String outcome = !incoming ? "Outgoing" : session.answered ? "Answered" : session.declined ? "Declined" : "Missed";
        try {
            JSONArray old = read();
            JSONArray list = new JSONArray();
            list.put(new JSONObject().put("title",session.title()).put("number",session.number)
                    .put("time",System.currentTimeMillis()).put("type",outcome));
            for (int i=0; i<old.length() && i<49; i++) list.put(old.get(i));
            Vox.app.prefs.edit().putString("history",list.toString()).apply();
        } catch (JSONException ignored) {}
    }
}
