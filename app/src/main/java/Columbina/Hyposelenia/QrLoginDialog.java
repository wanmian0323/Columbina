package Columbina.Hyposelenia;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.io.InputStream;

/** Presentation only. All QR requests, credentials and login decisions stay in Session. */
final class QrLoginDialog extends Dialog {
    private static final int GOLD = 0xffdfba57;
    private static final int INK = 0xff626368;
    private static final int MUTED = 0xff93959e;
    private final Activity owner;
    private final Runnable refresh;
    private final Page page;
    private final FrameLayout qr;
    private final ImageView image, stateIcon;
    private final ProgressBar spinner;
    private final LinearLayout state;
    private final TextView stateTitle, stateHint, status;
    private boolean refreshAllowed;

    QrLoginDialog(Activity activity, Runnable onRefresh, Runnable onClose) {
        super(new ContextThemeWrapper(activity, android.R.style.Theme_Material_Light_NoActionBar));
        owner = activity;
        refresh = onRefresh;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        Context context = getContext();
        page = new Page(context);
        page.setClickable(true);

        TextView account = text(context, "账号登录", 13, GOLD, true);
        account.setGravity(Gravity.CENTER);
        account.setSingleLine(true);
        account.setEllipsize(android.text.TextUtils.TruncateAt.END);
        account.setCompoundDrawables(icon(0, GOLD, 25), null, null, null);
        account.setCompoundDrawablePadding(dp(7));
        account.setPadding(dp(7), 0, dp(7), 0);
        account.setContentDescription("返回原神账号登录");
        account.setOnClickListener(view -> onClose.run());
        account.setBackground(ripple());
        ImageView close = new ImageView(context);
        close.setImageDrawable(new Symbol(1, 0xffbcbec7));
        close.setPadding(dp(13), dp(13), dp(13), dp(13));
        close.setContentDescription("关闭扫码登录");
        close.setBackground(ripple());
        close.setOnClickListener(view -> onClose.run());
        account.setFocusable(true);
        close.setFocusable(true);

        View logo;
        Drawable artwork = sdkLogo(activity);
        if (artwork != null) {
            ImageView mark = new ImageView(context);
            mark.setImageDrawable(artwork);
            mark.setColorFilter(0xff666666, PorterDuff.Mode.SRC_IN);
            mark.setScaleType(ImageView.ScaleType.FIT_CENTER);
            mark.setContentDescription("miHoYo");
            logo = mark;
        } else {
            TextView mark = text(context, "miHoYo", 36, 0xff666666, true);
            mark.setGravity(Gravity.CENTER);
            logo = mark;
        }

        qr = new FrameLayout(context);
        qr.setBackground(shape(Color.WHITE, 16, 0xffe4e5ec));
        qr.setPadding(dp(10), dp(10), dp(10), dp(10));
        qr.setFocusable(true);
        qr.setOnClickListener(view -> { if (refreshAllowed) refresh.run(); });
        image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setContentDescription("本次原神登录二维码");
        qr.addView(image, new FrameLayout.LayoutParams(-1, -1));

        state = new LinearLayout(context);
        state.setOrientation(LinearLayout.VERTICAL);
        state.setGravity(Gravity.CENTER);
        state.setPadding(dp(5), dp(5), dp(5), dp(5));
        spinner = new ProgressBar(context);
        spinner.getIndeterminateDrawable().setTint(GOLD);
        state.addView(spinner, new LinearLayout.LayoutParams(dp(28), dp(28)));
        stateIcon = new ImageView(context);
        state.addView(stateIcon, new LinearLayout.LayoutParams(dp(32), dp(32)));
        stateTitle = text(context, "", 15, INK, true);
        stateTitle.setGravity(Gravity.CENTER);
        stateTitle.setPadding(0, dp(10), 0, dp(3));
        state.addView(stateTitle, new LinearLayout.LayoutParams(-1, -2));
        stateHint = text(context, "", 12, MUTED, false);
        stateHint.setGravity(Gravity.CENTER);
        state.addView(stateHint, new LinearLayout.LayoutParams(-1, -2));
        qr.addView(state, new FrameLayout.LayoutParams(-1, -1));

        status = text(context, "", 13, MUTED, false);
        status.setGravity(Gravity.CENTER);
        status.setMaxLines(3);
        status.setLineSpacing(dp(2), 1f);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

        LinearLayout apps = new LinearLayout(context);
        apps.setGravity(Gravity.CENTER);
        TextView supported = text(context, "支持 APP：", 14, INK, true);
        supported.setGravity(Gravity.CENTER_VERTICAL);
        apps.addView(supported, new LinearLayout.LayoutParams(-2, -1));
        Drawable gameIcon = null, communityIcon = null;
        try { gameIcon = activity.getApplicationInfo().loadIcon(activity.getPackageManager()); }
        catch (RuntimeException ignored) {}
        try { communityIcon = activity.getPackageManager().getApplicationIcon("com.mihoyo.hyperion"); }
        catch (Exception ignored) {}
        addApp(apps, "原神", gameIcon, INK);
        addApp(apps, "米游社", communityIcon, 0xff38b9e9);

        page.card.addView(account);
        page.card.addView(close);
        page.card.addView(logo);
        page.card.addView(qr);
        page.card.addView(status);
        page.card.addView(apps);
        page.card.parts = new View[]{account, close, logo, qr, status, apps};
        setContentView(page);
        setCanceledOnTouchOutside(false);
        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(.46f);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false);
            if (Build.VERSION.SDK_INT >= 28) {
                WindowManager.LayoutParams params = window.getAttributes();
                params.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                window.setAttributes(params);
            }
        }
    }

    @Override protected void onStart() {
        super.onStart();
        Window window = getWindow();
        if (window != null) {
            window.setLayout(-1, -1);
            window.getDecorView().setSystemUiVisibility(
                    owner.getWindow().getDecorView().getSystemUiVisibility());
            window.getDecorView().requestApplyInsets();
        }
    }

    void loading() {
        showState(true, 3, "正在加载", "请稍候", false);
        status.setText("正在获取本次登录二维码…");
    }

    void code(Bitmap bitmap) {
        BitmapDrawable drawable = new BitmapDrawable(getContext().getResources(), bitmap);
        drawable.setFilterBitmap(false);
        drawable.setAntiAlias(false);
        image.setImageDrawable(drawable);
        image.setVisibility(View.VISIBLE);
        state.setVisibility(View.GONE);
        allowRefresh(true);
        qr.setContentDescription("原神登录二维码，点击可刷新");
        status.setText("请确保设备可信，扫码后在手机上确认\n点击二维码可刷新");
    }

    void scanned() {
        showState(false, 2, "扫码成功", "请在手机上确认", true);
        status.setText("等待账号所有者确认登录");
    }

    void verifying() {
        showState(true, 3, "正在验证", "请稍候", false);
        status.setText("已确认，请按原神提示完成后续校验");
    }

    void continuing() {
        showState(true, 3, "验证成功", "正在进入游戏", false);
        status.setText("正在继续原神登录…");
    }

    void failed(String message) {
        String title = message.contains("过期") || message.contains("失效") ? "二维码已失效" :
                message.contains("取消") ? "登录已取消" : "请刷新二维码";
        showState(false, 3, title, "点击重新获取", true);
        status.setText(message);
    }

    void clearCode() { image.setImageDrawable(null); }

    private void showState(boolean busy, int symbol, String title, String hint, boolean canRefresh) {
        clearCode();
        image.setVisibility(View.INVISIBLE);
        state.setVisibility(View.VISIBLE);
        spinner.setVisibility(busy ? View.VISIBLE : View.GONE);
        stateIcon.setVisibility(busy ? View.GONE : View.VISIBLE);
        stateIcon.setImageDrawable(new Symbol(symbol, GOLD));
        stateTitle.setText(title);
        stateHint.setText(hint);
        qr.setContentDescription(title + "，" + hint);
        allowRefresh(canRefresh);
    }

    private void allowRefresh(boolean allowed) {
        refreshAllowed = allowed;
        qr.setClickable(allowed);
        qr.setFocusable(allowed);
    }

    private void addApp(LinearLayout row, String name, Drawable icon, int color) {
        LinearLayout app = new LinearLayout(getContext());
        app.setGravity(Gravity.CENTER);
        app.setPadding(dp(6), 0, 0, 0);
        if (icon != null) {
            ImageView image = new ImageView(getContext());
            image.setImageDrawable(icon);
            image.setContentDescription(name);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(28), dp(28));
            size.rightMargin = dp(5);
            app.addView(image, size);
        }
        TextView label = text(getContext(), name, 12, color, true);
        label.setSingleLine(true);
        app.addView(label, new LinearLayout.LayoutParams(-2, -2));
        row.addView(app, new LinearLayout.LayoutParams(-2, -1));
    }

    private Drawable sdkLogo(Context context) {
        // This is the existing logo bundled with the game's SDK, not an online asset.
        try (InputStream input = context.getAssets().open("sdk/img/img_logo_default.png")) {
            return Drawable.createFromStream(input, "sdk-logo");
        } catch (Exception ignored) { return null; }
    }

    private TextView text(Context context, String value, int size, int color, boolean bold) {
        TextView text = new TextView(context);
        text.setText(value);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        text.setTextColor(color);
        text.setIncludeFontPadding(false);
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return text;
    }

    private Drawable icon(int kind, int color, int size) {
        Drawable drawable = new Symbol(kind, color);
        drawable.setBounds(0, 0, dp(size), dp(size));
        return drawable;
    }
    private Drawable ripple() {
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x22dfba57), null,
                shape(Color.WHITE, 8, 0));
    }
    private GradientDrawable shape(int color, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(Math.max(1, dp(1)), stroke);
        return shape;
    }
    private int dp(int value) {
        return Math.round(value * getContext().getResources().getDisplayMetrics().density);
    }

    /** The actual dialog window supplies its size; cutouts/insets are excluded. */
    private final class Page extends ViewGroup {
        final Card card;
        final Rect safe = new Rect();
        int left, top;
        Page(Context context) {
            super(context);
            card = new Card(context);
            card.setBackground(shape(Color.WHITE, 14, 0));
            card.setElevation(dp(8));
            addView(card);
        }
        @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets value = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                safe.set(value.left, value.top, value.right, value.bottom);
            } else {
                safe.set(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
                if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                    android.view.DisplayCutout cutout = insets.getDisplayCutout();
                    safe.set(Math.max(safe.left, cutout.getSafeInsetLeft()),
                            Math.max(safe.top, cutout.getSafeInsetTop()),
                            Math.max(safe.right, cutout.getSafeInsetRight()),
                            Math.max(safe.bottom, cutout.getSafeInsetBottom()));
                }
            }
            requestLayout();
            return insets;
        }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
            setMeasuredDimension(width, height);
            int availableWidth = Math.max(1, width - safe.left - safe.right - dp(24));
            int availableHeight = Math.max(1, height - safe.top - safe.bottom - dp(24));
            int cardHeight = Math.min(dp(510), availableHeight);
            int cardWidth = Math.min(Math.min(dp(620), availableWidth), Math.round(cardHeight * 1.22f));
            exact(card, cardWidth, cardHeight);
            left = safe.left + (width - safe.left - safe.right - cardWidth) / 2;
            top = safe.top + (height - safe.top - safe.bottom - cardHeight) / 2;
        }
        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            card.layout(left, top, left + card.getMeasuredWidth(), top + card.getMeasuredHeight());
        }
    }

    private final class Card extends ViewGroup {
        View[] parts;
        final Rect[] boxes = {new Rect(), new Rect(), new Rect(), new Rect(), new Rect(), new Rect()};
        Card(Context context) { super(context); }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
            setMeasuredDimension(width, height);
            if (parts == null) return;
            boolean large = height >= dp(440), medium = height >= dp(360);
            int header = dp(large ? 128 : medium ? 100 : 76);
            int logoWidth = dp(large ? 160 : medium ? 142 : 124);
            int logoHeight = logoWidth * 67 / 200;
            int logoY = dp(large ? 44 : medium ? 38 : 30);
            TextView account = (TextView) parts[0];
            int accountWidth = Math.min(width - dp(80), Math.max(dp(110),
                    (int) Math.ceil(account.getPaint().measureText(account.getText().toString())) + dp(46)));
            // On narrow windows, keep the full account control above the logo.
            if (dp(12) + accountWidth + dp(8) > (width - logoWidth) / 2) {
                logoY = Math.max(logoY, dp(58));
                header = Math.max(header, logoY + logoHeight + dp(12));
            }
            status.measure(MeasureSpec.makeMeasureSpec(Math.max(1, width - dp(36)), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(dp(78), MeasureSpec.AT_MOST));
            int statusHeight = Math.max(dp(large ? 44 : 38), status.getMeasuredHeight());
            int appsY = height - dp(large ? 76 : 46);
            int side = Math.max(1, Math.min(dp(248),
                    Math.min(width - dp(48), appsY - header - statusHeight - dp(17))));
            set(0, dp(12), dp(8), accountWidth, dp(44));
            set(1, width - dp(52), dp(6), dp(44), dp(44));
            set(2, (width - logoWidth) / 2, logoY, logoWidth, logoHeight);
            set(3, (width - side) / 2, header, side, side);
            set(4, dp(18), header + side + dp(7), width - dp(36), statusHeight);
            int appsWidth = Math.min(dp(288), width - dp(36));
            set(5, (width - appsWidth) / 2, appsY, appsWidth, dp(34));
            for (int i = 0; i < parts.length; i++)
                exact(parts[i], boxes[i].width(), boxes[i].height());
        }
        void set(int index, int x, int y, int width, int height) {
            boxes[index].set(x, y, x + Math.max(1, width), y + Math.max(1, height));
        }
        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            if (parts == null) return;
            for (int i = 0; i < parts.length; i++) {
                Rect box = boxes[i];
                parts[i].layout(box.left, box.top, box.right, box.bottom);
            }
        }
    }

    private static void exact(View view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(Math.max(1, width), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(Math.max(1, height), View.MeasureSpec.EXACTLY));
    }

    private static final class Symbol extends Drawable {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final int kind;
        Symbol(int kind, int color) {
            this.kind = kind;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.3f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }
        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            canvas.save();
            canvas.translate(bounds.left, bounds.top);
            canvas.scale(bounds.width() / 32f, bounds.height() / 32f);
            if (kind == 0) {
                canvas.drawRoundRect(3, 4, 29, 24, 3, 3, paint);
                canvas.drawLine(16, 24, 16, 29, paint);
                canvas.drawLine(10, 29, 22, 29, paint);
            } else if (kind == 1) {
                canvas.drawLine(6, 6, 26, 26, paint);
                canvas.drawLine(26, 6, 6, 26, paint);
            } else if (kind == 2) {
                canvas.drawCircle(16, 16, 13, paint);
                Path check = new Path();
                check.moveTo(9, 16); check.lineTo(14, 21); check.lineTo(23, 11);
                canvas.drawPath(check, paint);
            } else {
                canvas.drawArc(5, 5, 27, 27, 35, 290, false, paint);
                Path arrow = new Path();
                arrow.moveTo(21, 5); arrow.lineTo(28, 6); arrow.lineTo(27, 13);
                canvas.drawPath(arrow, paint);
            }
            canvas.restore();
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
