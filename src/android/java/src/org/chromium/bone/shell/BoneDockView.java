// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.shell;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.chromium.bone.BoneBar;
import org.chromium.bone.ui.BoneAccent;
import org.chromium.bone.ui.BoneIconDrawable;
import org.chromium.bone.ui.BoneIconDrawable.Glyph;
import org.chromium.bone.ui.BoneSurfaces;
import org.chromium.bone.ui.BoneTheme;
import org.chromium.bone.ui.BoneUiKit;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

/**
 * Bone's 54dp bottom dock: frosted glass pill ({@code [ Tabs | • Domain | Reload/Fwd | ••• ]})
 * with integrated loading progress bar, paired with a detached 54dp {@code +} circle.
 */
@NullMarked
public final class BoneDockView extends LinearLayout {
    public static final int GLASS_ALPHA = 0xF0;
    public static final int LIGHT_GLASS = (0xF4 << 24) | 0x00F6F6FA;
    public static final int DARK_GLASS = (0xEE << 24) | 0x0018181E;
    public static final int PRIVATE_GLASS = (0xF0 << 24) | 0x001E162C;
    private static final int LIGHT_ICON = 0xFFF5F5F8, DARK_ICON = 0xFF141418;

    /** Snapshot of a tab's domain capsule (used both for current state and 1:1 swipe previews). */
    public static final class TabPreview {
        public final String label;
        public final boolean hasPage, adShieldOn, pinned;
        public final int security;

        public TabPreview(
                String label, boolean hasPage, int security, boolean adShieldOn, boolean pinned) {
            this.label = label;
            this.hasPage = hasPage;
            this.security = security;
            this.adShieldOn = adShieldOn;
            this.pinned = pinned;
        }

        boolean sameAs(TabPreview o) {
            return hasPage == o.hasPage
                    && security == o.security
                    && adShieldOn == o.adShieldOn
                    && pinned == o.pinned
                    && label.equals(o.label);
        }
    }

    public interface Listener {
        void onNav();
        void onTabs();
        void onPlus();
        void onMenu(View anchor);
        void onDomainTap();
        default boolean onNavLongPress(View anchor) { return false; }
        default boolean onTabsLongPress(View anchor) { return false; }
        default boolean onPlusLongPress(View anchor) { return false; }
        default boolean onMenuLongPress(View anchor) { return false; }
        default boolean onDomainLongPress(View anchor) { return false; }
    }

    private final float mDp;
    private final GlassPillLayout mGlassPill;
    private final GradientDrawable mPillBase = new GradientDrawable();
    private final GradientDrawable mPlusBg = BoneSurfaces.oval(0, 0, 0);

    private final ImageButton mTabsButton, mNavButton, mMenuButton, mPlusButton;
    private final FrameLayout mDomainSlot;
    private final DomainRow mCurrentRow, mIncomingRow;
    private final RippleDrawable mPlusRipple;
    private final RippleDrawable[] mPillRipples;

    private final TabsIcon mTabsIcon;
    private final BoneIconDrawable mNavReloadIcon, mNavStopIcon, mNavForwardIcon, mMenuIcon, mPlusIcon;

    private int mNavState = BoneBar.NAV_RELOAD;
    private int mBasePillColor = LIGHT_GLASS, mBaseIconColor = DARK_ICON, mCurrentIconColor = DARK_ICON;
    private boolean mIncognito, mCurrentDarkPill;
    private TabPreview mCurrent = new TabPreview("", false, BoneChromeView.SECURITY_OK, true, false);
    private float mSwipeProgress, mLoadProgress, mLoadAlpha;
    private @Nullable TabPreview mSwipeIncoming;

    public BoneDockView(Context context, Listener listener) {
        super(context);
        mDp = context.getResources().getDisplayMetrics().density;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);

        int heightPx = Math.round(BoneBar.PILL_DP * mDp);
        mGlassPill = new GlassPillLayout(context);
        mGlassPill.setOrientation(HORIZONTAL);
        mGlassPill.setGravity(Gravity.CENTER_VERTICAL);
        mGlassPill.setClickable(true);
        mGlassPill.setPadding(Math.round(4 * mDp), 0, Math.round(4 * mDp), 0);
        mPillBase.setCornerRadius(100f * mDp);
        mGlassPill.setBackground(mPillBase);
        mGlassPill.setElevation(8f * mDp);
        mGlassPill.setOutlineProvider(BoneSurfaces.PILL_OUTLINE);

        mTabsIcon = new TabsIcon(mDp);
        mNavReloadIcon = new BoneIconDrawable(mDp, Glyph.RELOAD, 22f, 1.85f);
        mNavStopIcon = new BoneIconDrawable(mDp, Glyph.CLOSE, 20f, 1.85f);
        mNavForwardIcon = new BoneIconDrawable(mDp, Glyph.FORWARD, 22f, 1.85f);
        mMenuIcon = new BoneIconDrawable(mDp, Glyph.DOTS_HORIZONTAL, 22f, 1.85f);
        mPlusIcon = new BoneIconDrawable(mDp, Glyph.PLUS, 22f, 2.1f);

        int btnW = Math.round(42 * mDp);
        RippleDrawable tabsR = makePillRipple(true), navR = makePillRipple(true),
                menuR = makePillRipple(true), domR = makePillRipple(false);
        mPillRipples = new RippleDrawable[] {tabsR, navR, menuR, domR};

        mTabsButton = makeIconButton(context, mTabsIcon, "Tabs", btnW, tabsR);
        mNavButton = makeIconButton(context, mNavReloadIcon, "Reload", btnW, navR);
        mMenuButton = makeIconButton(context, mMenuIcon, "Control Center", btnW, menuR);
        mTabsButton.setOnClickListener(v -> listener.onTabs());
        mTabsButton.setOnLongClickListener(listener::onTabsLongPress);
        mNavButton.setOnClickListener(v -> listener.onNav());
        mNavButton.setOnLongClickListener(listener::onNavLongPress);
        mMenuButton.setOnClickListener(listener::onMenu);
        mMenuButton.setOnLongClickListener(listener::onMenuLongPress);

        mDomainSlot = new FrameLayout(context);
        mDomainSlot.setClipChildren(true);
        mDomainSlot.setClipToPadding(true);
        mDomainSlot.setPadding(Math.round(4 * mDp), 0, Math.round(4 * mDp), 0);
        mDomainSlot.setClickable(true);
        mDomainSlot.setContentDescription("Search or enter address");
        mDomainSlot.setBackground(domR);
        mDomainSlot.setOnClickListener(v -> listener.onDomainTap());
        mDomainSlot.setOnLongClickListener(v -> listener.onDomainLongPress(mGlassPill));

        mCurrentRow = new DomainRow(context, mDp);
        mIncomingRow = new DomainRow(context, mDp);
        mIncomingRow.setVisibility(View.GONE);
        mDomainSlot.addView(mCurrentRow, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        mDomainSlot.addView(mIncomingRow, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        mDomainSlot.addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, or, ob) -> {
                    if (mSwipeProgress != 0f || mSwipeIncoming != null) applySwipeTransforms();
                });

        mGlassPill.addView(mTabsButton);
        mGlassPill.addView(mDomainSlot, BoneUiKit.lpWeight(0, -1, 1f));
        mGlassPill.addView(mNavButton);
        mGlassPill.addView(mMenuButton);

        LayoutParams glassLp = BoneUiKit.lpWeight(0, heightPx, 1f);
        glassLp.setMarginEnd(Math.round(8 * mDp));
        addView(mGlassPill, glassLp);

        mPlusRipple =
                new RippleDrawable(
                        ColorStateList.valueOf(0x33FFFFFF),
                        mPlusBg,
                        BoneSurfaces.oval(Color.WHITE, Color.TRANSPARENT, 0));
        mPlusButton =
                makeIconButton(context, mPlusIcon, "New tab · Swipe up to scan QR", heightPx, mPlusRipple);
        mPlusButton.setElevation(8f * mDp);
        mPlusButton.setOutlineProvider(BoneSurfaces.OVAL_OUTLINE);
        mPlusButton.setOnClickListener(v -> listener.onPlus());
        mPlusButton.setOnLongClickListener(listener::onPlusLongPress);
        addView(mPlusButton, BoneUiKit.lp(heightPx, heightPx));

        applyColors();
        mCurrentRow.bind(mCurrent);
    }

    private ImageButton makeIconButton(
            Context ctx, Drawable icon, String desc, int widthPx, Drawable bg) {
        ImageButton btn = new ImageButton(ctx);
        btn.setImageDrawable(icon);
        btn.setScaleType(ImageView.ScaleType.CENTER);
        btn.setContentDescription(desc);
        btn.setTooltipText(desc);
        btn.setPadding(0, 0, 0, 0);
        btn.setBackground(bg);
        btn.setLayoutParams(BoneUiKit.lp(widthPx, -1));
        return btn;
    }

    private RippleDrawable makePillRipple(boolean circular) {
        GradientDrawable mask =
                circular
                        ? BoneSurfaces.oval(Color.WHITE, Color.TRANSPARENT, 0)
                        : BoneSurfaces.roundedRect(Color.WHITE, Math.round(100f * mDp));
        return new RippleDrawable(ColorStateList.valueOf(0x28FFFFFF), null, mask);
    }

    public boolean isIncognito() {
        return mIncognito;
    }

    public void setNavState(int state, boolean enabled) {
        if (mNavState != state) {
            mNavState = state;
            mNavButton.setImageDrawable(
                    state == BoneBar.NAV_FORWARD
                            ? mNavForwardIcon
                            : (state == BoneBar.NAV_STOP ? mNavStopIcon : mNavReloadIcon));
            String label =
                    state == BoneBar.NAV_FORWARD ? "Forward" : (state == BoneBar.NAV_STOP ? "Stop" : "Reload");
            mNavButton.setContentDescription(label);
            mNavButton.setTooltipText(label);
        }
        mNavButton.setEnabled(enabled);
        mNavButton.setImageAlpha(enabled ? 255 : 72);
    }

    public void setTabCount(int count) {
        if (mTabsIcon.setCount(count)) {
            mTabsButton.setContentDescription(count == 1 ? "1 open tab" : count + " open tabs");
            mTabsButton.invalidate();
        }
    }

    public void setDomainState(TabPreview next) {
        if (mCurrent.sameAs(next)) return;
        mCurrent = next;
        mCurrentRow.bind(next);
    }

    public void setLoadProgress(float progress, float alpha) {
        if (Math.abs(progress - mLoadProgress) < 0.002f && Math.abs(alpha - mLoadAlpha) < 0.002f) {
            return;
        }
        mLoadProgress = progress;
        mLoadAlpha = alpha;
        mGlassPill.invalidate();
    }

    public void copyStateFrom(BoneDockView other) {
        setThemeColors(other.mBasePillColor, other.mIncognito);
        setTabCount(other.mTabsIcon.mCount);
        setNavState(other.mNavState, other.mNavButton.isEnabled());
        setDomainState(other.mCurrent);
        setLoadProgress(other.mLoadProgress, other.mLoadAlpha);
    }

    public void setThemeColors(int pillColor, boolean incognito) {
        int glass = incognito ? PRIVATE_GLASS : ((GLASS_ALPHA << 24) | (pillColor & 0x00FFFFFF));
        int iconColor = BoneTheme.isDarkColor(glass) ? LIGHT_ICON : DARK_ICON;
        if (mBasePillColor == glass && mBaseIconColor == iconColor && mIncognito == incognito) return;
        mBasePillColor = glass;
        mBaseIconColor = iconColor;
        mIncognito = incognito;
        applyColors();
    }

    public boolean isPointOnPlusInParent(float parentX, float parentY) {
        if (getVisibility() != View.VISIBLE || getAlpha() < 0.3f) return false;
        float lx = parentX - getLeft() - getTranslationX();
        float ly = parentY - getTop() - getTranslationY();
        float slop = 6f * mDp;
        return lx >= mPlusButton.getLeft() - slop
                && lx <= mPlusButton.getRight() + slop
                && ly >= mPlusButton.getTop() - slop
                && ly <= mPlusButton.getBottom() + slop;
    }

    public Rect glassPillRectOnScreen() {
        int[] loc = new int[2];
        mGlassPill.getLocationOnScreen(loc);
        return new Rect(loc[0], loc[1], loc[0] + mGlassPill.getWidth(), loc[1] + mGlassPill.getHeight());
    }

    public void setSwipePreview(float progress, @Nullable TabPreview incoming) {
        float clamped = Math.max(-1f, Math.min(1f, progress));
        boolean incomingChanged = mSwipeIncoming != incoming;
        if (Math.abs(clamped - mSwipeProgress) < 0.001f && !incomingChanged) return;
        mSwipeProgress = clamped;
        mSwipeIncoming = incoming;
        if (incomingChanged && incoming != null) {
            mIncomingRow.bind(incoming);
            mIncomingRow.setTextColor(mCurrentIconColor);
        }
        applySwipeTransforms();
    }

    private void applySwipeTransforms() {
        float innerW = mDomainSlot.getWidth() - mDomainSlot.getPaddingLeft() - mDomainSlot.getPaddingRight();
        ShellStateReducer.DomainSlidePose pose =
                ShellStateReducer.computeDomainSlide(
                        mSwipeProgress, innerW > 0f ? innerW : Math.max(1f, 160f * mDp), mSwipeIncoming != null);
        mCurrentRow.setTranslationX(pose.currentTx);
        mCurrentRow.setAlpha(pose.currentAlpha);
        mIncomingRow.setVisibility(pose.showIncoming ? View.VISIBLE : View.GONE);
        mIncomingRow.setTranslationX(pose.showIncoming ? pose.incomingTx : 0f);
        mIncomingRow.setAlpha(pose.showIncoming ? pose.incomingAlpha : 0f);
    }

    public void refreshAccent() {
        applyColors();
    }

    private void applyColors() {
        Context ctx = getContext();
        int pill = mBasePillColor, icon = mBaseIconColor;
        boolean darkPill = BoneTheme.isDarkColor(pill);
        int strokeW = Math.max(1, Math.round(0.75f * mDp));

        mPillBase.setColor(pill);
        mPillBase.setStroke(strokeW, mIncognito ? 0x3CA78BFA : (darkPill ? 0x1EFFFFFF : 0x18000000));

        mPlusBg.setColor(BoneAccent.buttonFill(ctx, darkPill, mIncognito));
        mPlusBg.setStroke(strokeW, BoneAccent.buttonStroke(ctx, darkPill, mIncognito));
        mPlusIcon.setColor(BoneAccent.iconOnButton(ctx, darkPill, mIncognito));
        boolean lightGlassPlus = !darkPill && !mIncognito && BoneAccent.current(ctx).isGlass;
        mPlusRipple.setColor(ColorStateList.valueOf(lightGlassPlus ? 0x22000000 : 0x33FFFFFF));
        mPlusButton.invalidate();

        ColorStateList ripple = ColorStateList.valueOf(darkPill ? 0x2AFFFFFF : 0x1E000000);
        for (RippleDrawable r : mPillRipples) r.setColor(ripple);

        int pinAccent = BoneAccent.highlight(ctx, darkPill, mIncognito);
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

    private static final class DomainRow extends LinearLayout {
        private final View mShieldDot;
        private final GradientDrawable mDotBg = BoneSurfaces.oval(0, 0, 0);
        private final ImageView mPinBadge;
        private final BoneIconDrawable mPinGlyph;
        private final TextView mDomainText;

        DomainRow(Context ctx, float dp) {
            super(ctx);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER);

            mShieldDot = new View(ctx);
            mShieldDot.setBackground(mDotBg);
            LayoutParams dotLp = BoneUiKit.lp(Math.round(6 * dp), Math.round(6 * dp));
            dotLp.setMarginEnd(Math.round(6 * dp));
            addView(mShieldDot, dotLp);

            mPinGlyph = new BoneIconDrawable(dp, Glyph.PIN_FILLED, 12f, 1.5f);
            mPinBadge = new ImageView(ctx);
            mPinBadge.setImageDrawable(mPinGlyph);
            mPinBadge.setVisibility(View.GONE);
            LayoutParams pinLp = BoneUiKit.lp(Math.round(12 * dp), Math.round(12 * dp));
            pinLp.setMarginEnd(Math.round(5 * dp));
            addView(mPinBadge, pinLp);

            mDomainText = BoneUiKit.singleLineText(ctx, null, 14f, DARK_ICON, BoneTheme.TYPE_MEDIUM);
            mDomainText.setEllipsize(TextUtils.TruncateAt.START);
            mDomainText.setGravity(Gravity.CENTER);
            addView(mDomainText, BoneUiKit.lp(-2, -2));
        }

        void setTextColor(int color) { mDomainText.setTextColor(color); }

        void setPinColor(int color) {
            mPinGlyph.setColor(color);
            mPinBadge.invalidate();
        }

        void bind(TabPreview p) {
            boolean empty = !p.hasPage || p.label.isEmpty();
            mDomainText.setText(empty ? "Search" : p.label);
            mDomainText.setAlpha(empty ? 0.56f : 1f);
            boolean isHost = !empty && p.label.indexOf(' ') < 0 && p.label.indexOf('/') < 0;
            mDomainText.setEllipsize(isHost ? TextUtils.TruncateAt.START : TextUtils.TruncateAt.END);
            mShieldDot.setVisibility(empty ? View.GONE : View.VISIBLE);
            mPinBadge.setVisibility(!empty && p.pinned ? View.VISIBLE : View.GONE);
            if (!empty) {
                mDotBg.setColor(
                        p.security == BoneChromeView.SECURITY_DANGEROUS
                                ? BoneTheme.DANGER
                                : (p.security == BoneChromeView.SECURITY_WARNING
                                        ? BoneTheme.WARNING
                                        : (p.adShieldOn ? BoneTheme.SHIELD_ON_DOT : BoneTheme.SHIELD_OFF_DOT)));
            }
        }
    }

    private final class GlassPillLayout extends LinearLayout {
        private final Paint mProgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mClipPath = new Path();
        private final RectF mBounds = new RectF();

        GlassPillLayout(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
            mProgPaint.setStyle(Paint.Style.FILL);
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            float w = getWidth(), h = getHeight();
            if (mLoadAlpha <= 0.01f || w <= 0 || h <= 0) return;
            canvas.save();
            mBounds.set(0, 0, w, h);
            mClipPath.rewind();
            mClipPath.addRoundRect(mBounds, h / 2f, h / 2f, Path.Direction.CW);
            canvas.clipPath(mClipPath);
            float pad = 16 * mDp, barH = Math.max(2f, 2.2f * mDp);
            float fillW = Math.max(0f, w - 2 * pad) * Math.max(0.06f, Math.min(1f, mLoadProgress));
            int c = BoneAccent.highlight(getContext(), mCurrentDarkPill, mIncognito);
            mProgPaint.setColor(c);
            mProgPaint.setAlpha(Math.round(((c >>> 24) & 0xFF) * mLoadAlpha));
            canvas.drawRoundRect(
                    pad, h - barH - 1.5f * mDp, pad + fillW, h - 1.5f * mDp, barH / 2f, barH / 2f, mProgPaint);
            canvas.restore();
        }
    }

    private static final class TabsIcon extends Drawable {
        private final float mDp;
        private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mBox = new RectF();
        private final Rect mTextBounds = new Rect();
        int mCount = 1;

        TabsIcon(float dp) {
            mDp = dp;
            mStroke.setStyle(Paint.Style.STROKE);
            mStroke.setStrokeWidth(1.75f * dp);
            mStroke.setColor(DARK_ICON);
            mText.setColor(DARK_ICON);
            mText.setTextAlign(Paint.Align.CENTER);
            mText.setTypeface(BoneTheme.TYPE_MEDIUM_BOLD);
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

        @Override public int getIntrinsicWidth() { return Math.round(24 * mDp); }
        @Override public int getIntrinsicHeight() { return Math.round(24 * mDp); }
        @Override public void setColorFilter(@Nullable ColorFilter filter) {}
        @Override @SuppressWarnings("deprecation") public int getOpacity() { return PixelFormat.TRANSLUCENT; }

        @Override
        public void setAlpha(int alpha) {
            mStroke.setAlpha(alpha);
            mText.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float cx = b.exactCenterX(), cy = b.exactCenterY(), half = 8.4f * mDp;
            mBox.set(cx - half, cy - half, cx + half, cy + half);
            c.drawRoundRect(mBox, 4.8f * mDp, 4.8f * mDp, mStroke);
            String text = mCount > 99 ? "∞" : (mCount <= 0 ? "" : String.valueOf(mCount));
            if (text.isEmpty()) return;
            mText.setTextSize((text.length() > 1 ? 9.5f : 11f) * mDp);
            mText.getTextBounds(text, 0, text.length(), mTextBounds);
            c.drawText(text, cx, cy - mTextBounds.exactCenterY(), mText);
        }
    }
}
