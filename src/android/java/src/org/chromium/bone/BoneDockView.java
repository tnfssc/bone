// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.chromium.bone.shell.ShellStateReducer;
import org.chromium.bone.ui.BoneIconDrawable;
import org.chromium.bone.ui.BoneSurfaces;
import org.chromium.bone.ui.BoneTheme;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

/**
 * Bone's unified 54dp bottom dock: a frosted glass pill ({@code [ Tabs | • Domain | Reload/Fwd |
 * ••• ]}) with an integrated loading progress line, paired with a detached 54dp {@code +} circle.
 *
 * <p>Backed by {@link BoneIconDrawable}, {@link BoneTheme}, and {@link ShellStateReducer}.
 */
@NullMarked
final class BoneDockView extends LinearLayout {
    static final int GLASS_ALPHA = 0xF0;
    static final int LIGHT_GLASS = (0xF4 << 24) | 0x00F6F6FA;
    static final int DARK_GLASS = (0xEE << 24) | 0x0018181E;
    static final int PRIVATE_GLASS = (0xF0 << 24) | 0x001E162C;

    private static final int LIGHT_ICON = 0xFFF5F5F8;
    private static final int DARK_ICON = 0xFF141418;

    /** Lightweight snapshot of an adjacent tab's domain capsule for 1:1 horizontal swipe slides. */
    static final class TabPreview {
        final String label;
        final boolean hasPage;
        final int security;
        final boolean adShieldOn;
        final boolean pinned;

        TabPreview(
                String label,
                boolean hasPage,
                int security,
                boolean adShieldOn,
                boolean pinned) {
            this.label = label;
            this.hasPage = hasPage;
            this.security = security;
            this.adShieldOn = adShieldOn;
            this.pinned = pinned;
        }
    }

    interface Listener {
        void onNav();

        boolean onNavLongPress(View anchor);

        void onTabs();

        boolean onTabsLongPress(View anchor);

        void onPlus();

        boolean onPlusLongPress(View anchor);

        void onScan();

        void onMenu(View anchor);

        boolean onMenuLongPress(View anchor);

        void onDomainTap();

        boolean onDomainLongPress(View anchor);
    }

    private final float mDp;
    private final GlassPillLayout mGlassPill;
    private final GradientDrawable mPillBase = new GradientDrawable();
    private final GradientDrawable mPlusBg = new GradientDrawable();

    private final ImageButton mTabsButton;
    private final FrameLayout mDomainSlot;
    private final DomainRow mCurrentRow;
    private final DomainRow mIncomingRow;
    private final ImageButton mNavButton;
    private final ImageButton mMenuButton;
    private final ImageButton mPlusButton;
    private final RippleDrawable mPlusRipple;
    private final RippleDrawable mTabsRipple;
    private final RippleDrawable mDomainRipple;
    private final RippleDrawable mNavRipple;
    private final RippleDrawable mMenuRipple;

    private final TabsIcon mTabsIcon;
    private final BoneIconDrawable mNavReloadIcon;
    private final BoneIconDrawable mNavStopIcon;
    private final BoneIconDrawable mNavForwardIcon;
    private final BoneIconDrawable mMenuIcon;
    private final BoneIconDrawable mPlusIcon;

    private int mNavState = BoneBar.NAV_RELOAD;
    private int mBasePillColor = LIGHT_GLASS;
    private int mBaseIconColor = DARK_ICON;
    private boolean mIncognito;
    private boolean mAdShieldOn = true;
    private boolean mPinned;
    private boolean mHasPage;
    private int mSecurity = BoneChromeView.SECURITY_OK;
    private String mDomain = "";
    private int mCurrentIconColor = DARK_ICON;
    private boolean mCurrentDarkPill;

    private float mSwipeProgress;
    private @Nullable TabPreview mSwipeIncoming;
    private float mLoadProgress;
    private float mLoadAlpha;

    BoneDockView(Context context, Listener listener) {
        super(context);
        mDp = context.getResources().getDisplayMetrics().density;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);

        int heightPx = Math.round(BoneBar.PILL_DP * mDp);
        int gapPx = Math.round(8 * mDp);

        mGlassPill = new GlassPillLayout(context);
        mGlassPill.setOrientation(HORIZONTAL);
        mGlassPill.setGravity(Gravity.CENTER_VERTICAL);
        mGlassPill.setClickable(true);
        mGlassPill.setPadding(Math.round(4 * mDp), 0, Math.round(4 * mDp), 0);
        mPillBase.setCornerRadius(100f * mDp);
        mGlassPill.setBackground(mPillBase);
        mGlassPill.setElevation(8f * mDp);
        mGlassPill.setOutlineProvider(
                new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        int h = view.getHeight();
                        outline.setRoundRect(0, 0, view.getWidth(), h, h / 2f);
                    }
                });

        mTabsIcon = new TabsIcon(mDp);
        mNavReloadIcon = new BoneIconDrawable(mDp, BoneIconDrawable.Glyph.RELOAD, 22f, 1.85f);
        mNavStopIcon = new BoneIconDrawable(mDp, BoneIconDrawable.Glyph.CLOSE, 20f, 1.85f);
        mNavForwardIcon = new BoneIconDrawable(mDp, BoneIconDrawable.Glyph.FORWARD, 22f, 1.85f);
        mMenuIcon = new BoneIconDrawable(mDp, BoneIconDrawable.Glyph.DOTS_HORIZONTAL, 22f, 1.85f);
        mPlusIcon = new BoneIconDrawable(mDp, BoneIconDrawable.Glyph.PLUS, 22f, 2.1f);

        int btnW = Math.round(42 * mDp);
        mTabsButton = makeIconButton(context, mTabsIcon, "Tabs", btnW);
        mNavButton = makeIconButton(context, mNavReloadIcon, "Reload", btnW);
        mMenuButton = makeIconButton(context, mMenuIcon, "Control Center", btnW);

        mTabsButton.setOnClickListener(v -> listener.onTabs());
        mTabsButton.setOnLongClickListener(v -> listener.onTabsLongPress(v));
        mNavButton.setOnClickListener(v -> listener.onNav());
        mNavButton.setOnLongClickListener(v -> listener.onNavLongPress(v));
        mMenuButton.setOnClickListener(v -> listener.onMenu(v));
        mMenuButton.setOnLongClickListener(v -> listener.onMenuLongPress(v));

        mTabsRipple = makePillRipple(true);
        mTabsButton.setBackground(mTabsRipple);
        mNavRipple = makePillRipple(true);
        mNavButton.setBackground(mNavRipple);
        mMenuRipple = makePillRipple(true);
        mMenuButton.setBackground(mMenuRipple);

        mDomainSlot = new FrameLayout(context);
        mDomainSlot.setClipChildren(true);
        mDomainSlot.setClipToPadding(true);
        mDomainSlot.setPadding(Math.round(4 * mDp), 0, Math.round(4 * mDp), 0);
        mDomainSlot.setClickable(true);
        mDomainSlot.setContentDescription("Search or enter address");
        mDomainRipple = makePillRipple(false);
        mDomainSlot.setBackground(mDomainRipple);
        mDomainSlot.setOnClickListener(v -> listener.onDomainTap());
        mDomainSlot.setOnLongClickListener(v -> listener.onDomainLongPress(mGlassPill));

        mCurrentRow = new DomainRow(context, mDp);
        mIncomingRow = new DomainRow(context, mDp);
        mIncomingRow.setVisibility(View.GONE);
        mDomainSlot.addView(
                mCurrentRow,
                new FrameLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
        mDomainSlot.addView(
                mIncomingRow,
                new FrameLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
        mDomainSlot.addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, or, ob) -> {
                    if (mSwipeProgress != 0f || mSwipeIncoming != null) applySwipeTransforms();
                });

        mGlassPill.addView(mTabsButton);
        mGlassPill.addView(mDomainSlot, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        mGlassPill.addView(mNavButton);
        mGlassPill.addView(mMenuButton);

        LayoutParams glassLp = new LayoutParams(0, heightPx, 1f);
        glassLp.setMarginEnd(gapPx);
        addView(mGlassPill, glassLp);

        mPlusButton = new ImageButton(context);
        mPlusButton.setImageDrawable(mPlusIcon);
        mPlusButton.setScaleType(ImageView.ScaleType.CENTER);
        mPlusButton.setContentDescription("New tab · Swipe up to scan QR");
        mPlusButton.setTooltipText("New tab · Swipe up to scan QR");
        mPlusButton.setPadding(0, 0, 0, 0);
        mPlusBg.setShape(GradientDrawable.OVAL);
        GradientDrawable mask = BoneSurfaces.oval(Color.WHITE, Color.TRANSPARENT, 0);
        mPlusRipple = new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), mPlusBg, mask);
        mPlusButton.setBackground(mPlusRipple);
        mPlusButton.setElevation(8f * mDp);
        mPlusButton.setOutlineProvider(
                new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        outline.setOval(0, 0, view.getWidth(), view.getHeight());
                    }
                });
        mPlusButton.setOnClickListener(v -> listener.onPlus());
        mPlusButton.setOnLongClickListener(v -> listener.onPlusLongPress(v));
        addView(mPlusButton, new LayoutParams(heightPx, heightPx));

        applyColors();
        syncDomainUi();
    }

    private ImageButton makeIconButton(
            Context context, Drawable icon, String description, int widthPx) {
        ImageButton button = new ImageButton(context);
        button.setImageDrawable(icon);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setContentDescription(description);
        button.setTooltipText(description);
        button.setPadding(0, 0, 0, 0);
        button.setLayoutParams(new LayoutParams(widthPx, LayoutParams.MATCH_PARENT));
        return button;
    }

    private RippleDrawable makePillRipple(boolean circular) {
        GradientDrawable mask =
                circular
                        ? BoneSurfaces.oval(Color.WHITE, Color.TRANSPARENT, 0)
                        : BoneSurfaces.roundedRect(Color.WHITE, Math.round(100f * mDp));
        return new RippleDrawable(ColorStateList.valueOf(0x28FFFFFF), null, mask);
    }

    boolean isIncognito() {
        return mIncognito;
    }

    void setNavState(int state, boolean enabled) {
        if (mNavState != state) {
            mNavState = state;
            Drawable icon =
                    state == BoneBar.NAV_FORWARD
                            ? mNavForwardIcon
                            : (state == BoneBar.NAV_STOP ? mNavStopIcon : mNavReloadIcon);
            String label =
                    state == BoneBar.NAV_FORWARD
                            ? "Forward"
                            : (state == BoneBar.NAV_STOP ? "Stop" : "Reload");
            mNavButton.setImageDrawable(icon);
            mNavButton.setContentDescription(label);
            mNavButton.setTooltipText(label);
        }
        mNavButton.setEnabled(enabled);
        mNavButton.setImageAlpha(enabled ? 255 : 72);
    }

    void setTabCount(int count) {
        if (mTabsIcon.setCount(count)) {
            mTabsButton.setContentDescription(count == 1 ? "1 open tab" : count + " open tabs");
            mTabsButton.invalidate();
        }
    }

    void setDomainState(
            String label, boolean hasPage, int security, boolean adShieldOn, boolean pinned) {
        if (label.equals(mDomain)
                && hasPage == mHasPage
                && security == mSecurity
                && adShieldOn == mAdShieldOn
                && pinned == mPinned) {
            return;
        }
        mDomain = label;
        mHasPage = hasPage;
        mSecurity = security;
        mAdShieldOn = adShieldOn;
        mPinned = pinned;
        syncDomainUi();
    }

    void setLoadProgress(float progress, float alpha) {
        if (Math.abs(progress - mLoadProgress) < 0.002f && Math.abs(alpha - mLoadAlpha) < 0.002f) {
            return;
        }
        mLoadProgress = progress;
        mLoadAlpha = alpha;
        mGlassPill.invalidate();
    }

    void copyStateFrom(BoneDockView other) {
        setThemeColors(other.mBasePillColor, other.mIncognito);
        setTabCount(other.mTabsIcon.count());
        setNavState(other.mNavState, other.mNavButton.isEnabled());
        setDomainState(
                other.mDomain, other.mHasPage, other.mSecurity, other.mAdShieldOn, other.mPinned);
        setLoadProgress(other.mLoadProgress, other.mLoadAlpha);
    }

    void setThemeColors(int pillColor, boolean incognito) {
        int glass = incognito ? PRIVATE_GLASS : ((GLASS_ALPHA << 24) | (pillColor & 0x00FFFFFF));
        int iconColor = BoneTheme.isDarkColor(glass) ? LIGHT_ICON : DARK_ICON;
        if (mBasePillColor == glass && mBaseIconColor == iconColor && mIncognito == incognito) {
            return;
        }
        mBasePillColor = glass;
        mBaseIconColor = iconColor;
        mIncognito = incognito;
        applyColors();
    }

    boolean isPointOnPlusInParent(float parentX, float parentY) {
        if (getVisibility() != View.VISIBLE || getAlpha() < 0.3f) return false;
        float lx = parentX - getLeft() - getTranslationX();
        float ly = parentY - getTop() - getTranslationY();
        float slop = 6f * mDp;
        return lx >= mPlusButton.getLeft() - slop
                && lx <= mPlusButton.getRight() + slop
                && ly >= mPlusButton.getTop() - slop
                && ly <= mPlusButton.getBottom() + slop;
    }

    Rect glassPillRectOnScreen() {
        int[] loc = new int[2];
        mGlassPill.getLocationOnScreen(loc);
        return new Rect(
                loc[0], loc[1], loc[0] + mGlassPill.getWidth(), loc[1] + mGlassPill.getHeight());
    }

    View menuAnchor() {
        return mMenuButton;
    }

    View tabsAnchor() {
        return mTabsButton;
    }

    void setSwipePreview(float progress, @Nullable TabPreview incoming) {
        float clamped = Math.max(-1f, Math.min(1f, progress));
        boolean incomingChanged = mSwipeIncoming != incoming;
        if (Math.abs(clamped - mSwipeProgress) < 0.001f && !incomingChanged) return;
        mSwipeProgress = clamped;
        mSwipeIncoming = incoming;
        if (incomingChanged && incoming != null) {
            mIncomingRow.bind(
                    incoming.label,
                    incoming.hasPage,
                    incoming.security,
                    incoming.adShieldOn,
                    incoming.pinned);
            mIncomingRow.setTextColor(mCurrentIconColor);
        }
        applySwipeTransforms();
    }

    private void applySwipeTransforms() {
        float innerW =
                mDomainSlot.getWidth()
                        - mDomainSlot.getPaddingLeft()
                        - mDomainSlot.getPaddingRight();
        float slotW = innerW > 0f ? innerW : Math.max(1f, 160f * mDp);
        ShellStateReducer.DomainSlidePose pose =
                ShellStateReducer.computeDomainSlide(mSwipeProgress, slotW, mSwipeIncoming != null);
        mCurrentRow.setTranslationX(pose.currentTx);
        mCurrentRow.setAlpha(pose.currentAlpha);
        if (pose.showIncoming) {
            mIncomingRow.setVisibility(View.VISIBLE);
            mIncomingRow.setTranslationX(pose.incomingTx);
            mIncomingRow.setAlpha(pose.incomingAlpha);
        } else {
            mIncomingRow.setVisibility(View.GONE);
            mIncomingRow.setTranslationX(0f);
            mIncomingRow.setAlpha(0f);
        }
    }

    private void syncDomainUi() {
        mCurrentRow.bind(mDomain, mHasPage, mSecurity, mAdShieldOn, mPinned);
    }

    void refreshAccent() {
        applyColors();
    }

    private void applyColors() {
        Context context = getContext();
        int pill = mBasePillColor;
        int icon = mBaseIconColor;
        boolean darkPill = BoneTheme.isDarkColor(pill);

        mPillBase.setColor(pill);
        mPillBase.setStroke(
                Math.max(1, Math.round(0.75f * mDp)),
                mIncognito ? 0x3CA78BFA : (darkPill ? 0x1EFFFFFF : 0x18000000));

        int plusFill = BoneAccent.buttonFill(context, darkPill, mIncognito);
        int plusStroke = BoneAccent.buttonStroke(context, darkPill, mIncognito);
        int plusInk = BoneAccent.iconOnButton(context, darkPill, mIncognito);
        mPlusBg.setColor(plusFill);
        mPlusBg.setStroke(Math.max(1, Math.round(0.75f * mDp)), plusStroke);
        mPlusIcon.setColor(plusInk);
        boolean lightGlassPlus = !darkPill && !mIncognito && BoneAccent.isGlass(context);
        mPlusRipple.setColor(ColorStateList.valueOf(lightGlassPlus ? 0x22000000 : 0x33FFFFFF));
        mPlusButton.invalidate();

        ColorStateList pillRippleColor =
                ColorStateList.valueOf(darkPill ? 0x2AFFFFFF : 0x1E000000);
        mTabsRipple.setColor(pillRippleColor);
        mDomainRipple.setColor(pillRippleColor);
        mNavRipple.setColor(pillRippleColor);
        mMenuRipple.setColor(pillRippleColor);

        int pinAccent = BoneAccent.highlight(context, darkPill, mIncognito);
        mCurrentRow.setPinColor(pinAccent);
        mIncomingRow.setPinColor(pinAccent);

        if (icon != mCurrentIconColor || darkPill != mCurrentDarkPill) {
            mCurrentIconColor = icon;
            mCurrentDarkPill = darkPill;
            mTabsIcon.setColor(icon);
            mNavReloadIcon.setColor(icon);
            mNavStopIcon.setColor(icon);
            mNavForwardIcon.setColor(icon);
            mMenuIcon.setColor(icon);
            mCurrentRow.setTextColor(icon);
            mIncomingRow.setTextColor(icon);
            mTabsButton.invalidate();
            mNavButton.invalidate();
            mMenuButton.invalidate();
        }
        mGlassPill.invalidate();
        invalidate();
    }

    static boolean isDark(int color) {
        return BoneTheme.isDarkColor(color);
    }

    /** Single domain capsule row (shield dot + pin badge + domain label). */
    private static final class DomainRow extends LinearLayout {
        private final View mShieldDot;
        private final GradientDrawable mDotBg = new GradientDrawable();
        private final ImageView mPinBadge;
        private final BoneIconDrawable mPinGlyph;
        private final TextView mDomainText;

        DomainRow(Context context, float dp) {
            super(context);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER);

            mDotBg.setShape(GradientDrawable.OVAL);
            mShieldDot = new View(context);
            mShieldDot.setBackground(mDotBg);
            int dotSize = Math.round(6 * dp);
            LayoutParams dotLp = new LayoutParams(dotSize, dotSize);
            dotLp.setMarginEnd(Math.round(6 * dp));
            addView(mShieldDot, dotLp);

            mPinGlyph = new BoneIconDrawable(dp, BoneIconDrawable.Glyph.PIN_FILLED, 12f, 1.5f);
            mPinBadge = new ImageView(context);
            mPinBadge.setImageDrawable(mPinGlyph);
            mPinBadge.setVisibility(View.GONE);
            int pinSize = Math.round(12 * dp);
            LayoutParams pinLp = new LayoutParams(pinSize, pinSize);
            pinLp.setMarginEnd(Math.round(5 * dp));
            addView(mPinBadge, pinLp);

            mDomainText = new TextView(context);
            mDomainText.setTextColor(DARK_ICON);
            mDomainText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            mDomainText.setTypeface(BoneTheme.TYPE_MEDIUM);
            mDomainText.setSingleLine(true);
            mDomainText.setEllipsize(TextUtils.TruncateAt.START);
            mDomainText.setGravity(Gravity.CENTER);
            addView(
                    mDomainText,
                    new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        }

        void setTextColor(int color) {
            mDomainText.setTextColor(color);
        }

        void setPinColor(int color) {
            mPinGlyph.setColor(color);
            mPinBadge.invalidate();
        }

        void bind(String label, boolean hasPage, int security, boolean adShieldOn, boolean pinned) {
            boolean showEmpty = !hasPage || label.isEmpty();
            mDomainText.setText(showEmpty ? "Search" : label);
            mDomainText.setAlpha(showEmpty ? 0.56f : 1f);
            boolean isHost = !showEmpty && label.indexOf(' ') < 0 && label.indexOf('/') < 0;
            mDomainText.setEllipsize(
                    isHost ? TextUtils.TruncateAt.START : TextUtils.TruncateAt.END);

            if (showEmpty) {
                mShieldDot.setVisibility(View.GONE);
                mPinBadge.setVisibility(View.GONE);
            } else {
                mShieldDot.setVisibility(View.VISIBLE);
                int dotColor =
                        security == BoneChromeView.SECURITY_DANGEROUS
                                ? BoneTheme.DANGER
                                : (security == BoneChromeView.SECURITY_WARNING
                                        ? BoneTheme.WARNING
                                        : (adShieldOn
                                                ? BoneTheme.SHIELD_ON_DOT
                                                : BoneTheme.SHIELD_OFF_DOT));
                mDotBg.setColor(dotColor);
                mPinBadge.setVisibility(pinned ? View.VISIBLE : View.GONE);
            }
        }
    }

    /** Glass pill container drawing the integrated bottom loading progress line. */
    private final class GlassPillLayout extends LinearLayout {
        private final Paint mProgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mClipPath = new Path();
        private final RectF mBounds = new RectF();

        GlassPillLayout(Context context) {
            super(context);
            setWillNotDraw(false);
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            if (mLoadAlpha <= 0.01f) return;
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;

            canvas.save();
            mBounds.set(0, 0, w, h);
            mClipPath.rewind();
            mClipPath.addRoundRect(mBounds, h / 2f, h / 2f, Path.Direction.CW);
            canvas.clipPath(mClipPath);

            float pad = 16 * mDp;
            float trackW = Math.max(0f, w - 2 * pad);
            float fillW = trackW * Math.max(0.06f, Math.min(1f, mLoadProgress));
            float barH = Math.max(2f, 2.2f * mDp);
            mProgPaint.setStyle(Paint.Style.FILL);
            int progColor = BoneAccent.highlight(getContext(), mCurrentDarkPill, mIncognito);
            mProgPaint.setColor(progColor);
            mProgPaint.setAlpha(Math.round(((progColor >>> 24) & 0xFF) * mLoadAlpha));
            canvas.drawRoundRect(
                    pad,
                    h - barH - 1.5f * mDp,
                    pad + fillW,
                    h - 1.5f * mDp,
                    barH / 2f,
                    barH / 2f,
                    mProgPaint);
            canvas.restore();
        }
    }

    /** Crisp 18dp rounded squircle with centered tab count (or ∞ for 100+). */
    private static final class TabsIcon extends Drawable {
        private final float mDp;
        private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mBox = new RectF();
        private final Rect mTextBounds = new Rect();
        private int mCount = 1;

        TabsIcon(float dp) {
            mDp = dp;
            mStroke.setStyle(Paint.Style.STROKE);
            mStroke.setStrokeWidth(1.75f * dp);
            mStroke.setColor(DARK_ICON);
            mText.setColor(DARK_ICON);
            mText.setTextAlign(Paint.Align.CENTER);
            mText.setTypeface(BoneTheme.TYPE_MEDIUM_BOLD);
        }

        int count() {
            return mCount;
        }

        boolean setCount(int count) {
            int clamped = Math.max(0, count);
            if (mCount == clamped) return false;
            mCount = clamped;
            invalidateSelf();
            return true;
        }

        void setColor(int color) {
            mStroke.setColor(color);
            mText.setColor(color);
            invalidateSelf();
        }

        @Override
        public int getIntrinsicWidth() {
            return Math.round(24 * mDp);
        }

        @Override
        public int getIntrinsicHeight() {
            return Math.round(24 * mDp);
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float half = 8.4f * mDp;
            mBox.set(cx - half, cy - half, cx + half, cy + half);
            c.drawRoundRect(mBox, 4.8f * mDp, 4.8f * mDp, mStroke);

            String text = mCount > 99 ? "∞" : (mCount <= 0 ? "" : String.valueOf(mCount));
            if (text.isEmpty()) return;
            mText.setTextSize((text.length() > 1 ? 9.5f : 11f) * mDp);
            mText.getTextBounds(text, 0, text.length(), mTextBounds);
            c.drawText(text, cx, cy - mTextBounds.exactCenterY(), mText);
        }

        @Override
        public void setAlpha(int alpha) {
            mStroke.setAlpha(alpha);
            mText.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter filter) {}

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
