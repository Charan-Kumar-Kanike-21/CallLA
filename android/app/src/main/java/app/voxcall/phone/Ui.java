package app.voxcall.phone;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.util.function.Consumer;

@SuppressWarnings("deprecation")
final class Ui {
    static final int WHITE = 0xffffffff, PAPER = 0xfff5f8fa, INK = 0xff152437, MUTED = 0xff56687b;
    static final int MINT = 0xffe0f5f0, GREEN = 0xff007d70, RED = 0xffc7394a, DARK = 0xff0b2632;
    static final int HINT = 0xffb8d3d8, LINE = 0xffd9e2e9;
    static final int MATCH = -1, WRAP = -2;
    final Activity a;
    final LinearLayout layout, body;
    final ScrollView scroll;
    LinearLayout footer;

    Ui(Activity activity) {
        a = activity;
        layout = column();
        layout.setBackgroundColor(PAPER);
        if (Build.VERSION.SDK_INT >= 30) {
            a.getWindow().setDecorFitsSystemWindows(false);
            layout.setOnApplyWindowInsetsListener((view,insets) -> {
                android.graphics.Insets pad = insets.getInsets(WindowInsets.Type.systemBars() |
                        WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(pad.left,pad.top,pad.right,pad.bottom);
                return insets;
            });
        }
        body = column();
        int inset = Math.max(16,(a.getResources().getConfiguration().screenWidthDp-560)/2);
        body.setPadding(dp(inset),dp(12),dp(inset),dp(18));
        scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.addView(body,new ScrollView.LayoutParams(MATCH,WRAP));
        layout.addView(scroll,new LinearLayout.LayoutParams(MATCH,0,1));
        a.setContentView(layout);
    }
    int dp(int size) { return Math.round(size * a.getResources().getDisplayMetrics().density); }
    GradientDrawable surface(int color,int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (color == WHITE) d.setStroke(dp(1),LINE);
        return d;
    }
    LinearLayout column() {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }
    LinearLayout row() {
        LinearLayout box = new LinearLayout(a);
        box.setGravity(Gravity.CENTER_VERTICAL);
        return box;
    }
    LinearLayout card(int color) {
        LinearLayout box = column();
        box.setBackground(surface(color,19));
        box.setPadding(dp(17),dp(12),dp(17),dp(17));
        add(body,box,12);
        return box;
    }
    void add(LinearLayout box,View child,int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH,WRAP);
        p.topMargin = dp(top);
        box.addView(child,p);
    }
    void flex(LinearLayout box,View child,int gap) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,WRAP,1f);
        p.setMarginStart(dp(gap));
        box.addView(child,p);
    }
    TextView text(String label,int sp,int color,boolean strong) {
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(strong ? "sans-serif-medium" : "sans-serif",Typeface.NORMAL));
        t.setLetterSpacing(strong ? -.022f : 0);
        t.setLineSpacing(0,1.1f);
        t.setPadding(0,dp(3),0,dp(3));
        return t;
    }
    TextView center(LinearLayout parent,String line,int size,int color,boolean bold) {
        TextView t = text(line,size,color,bold);
        t.setGravity(Gravity.CENTER);
        add(parent,t,0);
        return t;
    }
    void title(String title) { add(body,text(title,26,INK,true),8); }
    Button button(String label,int fill,int fg,Runnable action) {
        Button b = new Button(a);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setText(label);
        b.setTextColor(fg);
        b.setTextSize(15);
        b.setLetterSpacing(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(48));
        b.setPadding(dp(7),dp(9),dp(7),dp(9));
        b.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x2459b8a7),surface(fill,13),null));
        b.setOnClickListener(v -> action.run());
        return b;
    }
    Button primary(String label,Runnable action) { return button(label,GREEN,WHITE,action); }
    Button plain(String label,Runnable action) { return button(label,MINT,GREEN,action); }
    Switch toggle(String label,boolean checked,Consumer<Boolean> action) {
        Switch sw = new Switch(a);
        sw.setText(label);
        sw.setTextSize(14);
        sw.setTextColor(checked ? GREEN : INK);
        sw.setMinHeight(dp(48));
        sw.setSwitchPadding(dp(10));
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener((v,on) -> action.accept(on));
        return sw;
    }
    EditText input(String text,String hint) {
        EditText field = new EditText(a);
        field.setTextSize(16);
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        field.setSingleLine();
        field.setHint(hint);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(60)});
        field.setBackground(surface(WHITE,11));
        field.setPadding(dp(12),dp(10),dp(12),dp(10));
        field.setMinimumHeight(dp(48));
        field.setText(text);
        return field;
    }
    void art(LinearLayout box,String initials) {
        View view = new View(a) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                float x = getWidth()/2f, y = getHeight()/2f, radius = Math.min(y*.62f,x*.27f);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(getResources().getDisplayMetrics().density*.8f);
                p.setColor(0x4527e2ce);
                for (int i=0;i<18;i++) {
                    Path path = new Path();
                    path.moveTo(0,y);
                    for (int j=0;j<=90;j++) {
                        float t = j/90f;
                        path.lineTo(2*x*t, y + radius*(float)Math.sin(t*15+.08*i)*(.85f-i/14f));
                    }
                    c.drawPath(path,p);
                }
                c.drawCircle(x,y,radius*1.4f,p);
                c.drawCircle(x,y,radius*1.2f,p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xff0e8079);
                c.drawCircle(x,y,radius,p);
                p.setColor(WHITE);
                if (!initials.isEmpty()) {
                    p.setTextSize(radius*.96f);
                    p.setTypeface(Typeface.DEFAULT_BOLD);
                    p.setTextAlign(Paint.Align.CENTER);
                    c.drawText(initials,x,y-(p.ascent()+p.descent())/2,p);
                } else {
                    p.setStrokeCap(Paint.Cap.ROUND);
                    p.setStrokeWidth(radius*.105f);
                    for (int i=-2;i<=2;i++) {
                        float h=radius*(.53f-.17f*Math.abs(i));
                        c.drawLine(x+i*radius*.21f,y-h,x+i*radius*.21f,y+h,p);
                    }
                }
            }
        };
        box.addView(view,new LinearLayout.LayoutParams(MATCH,dp(114)));
    }
    void keypad(LinearLayout box,Consumer<Character> tone) {
        for (String digits : new String[]{"123","456","789","*0#"}) {
            LinearLayout row = row();
            for (char digit : digits.toCharArray()) {
                Button b = button(String.valueOf(digit),WHITE,INK,() -> tone.accept(digit));
                b.setTextSize(22);
                if (digit == '0') b.setOnLongClickListener(v -> { tone.accept('+'); return true; });
                flex(row,b,row.getChildCount() == 0 ? 0 : 8);
            }
            add(box,row,8);
        }
    }
}
