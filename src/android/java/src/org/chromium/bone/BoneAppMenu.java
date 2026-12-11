// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.content.Context;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.R;
import org.chromium.chrome.browser.ui.appmenu.AppMenuHandler;
import org.chromium.chrome.browser.ui.appmenu.AppMenuItemProperties;
import org.chromium.ui.modelutil.MVCListAdapter.ListItem;
import org.chromium.ui.modelutil.MVCListAdapter.ModelList;

import java.util.Set;

/**
 * The app menu entries Bone drops, by menu item id. Called at the end of
 * TabbedAppMenuPropertiesDelegate.buildMenuModelList() (one upstream line), so it covers the page,
 * empty-state, incognito and overview menus alike. Why each goes:
 * .agents/notes/config/chrome-surface-audit.md. To bring one back, delete its id here.
 */
@NullMarked
public final class BoneAppMenu {
    private BoneAppMenu() {}

    /**
     * Rows that only make sense to drop beside Bone's bar and switcher (phones). On a tablet,
     * where Bone keeps upstream's toolbar, tab strip and Hub, they stay.
     */
    private static final Set<Integer> HIDDEN_WITH_BAR =
            Set.of(
                    // "+" on the bar opens search; there is no new tab page to open.
                    R.id.new_tab_menu_id,
                    // Drop the Chrome top icon header row on phones to keep the kebab menu short.
                    R.id.icon_row_menu_id,
                    // Bone's switcher shows tabs flat; no tab groups to make.
                    R.id.add_to_group_menu_id,
                    R.id.create_new_tab_group_menu_id,
                    R.id.new_tab_group_menu_id,
                    R.id.tab_groups_parent_menu_id,
                    // A one-window phone browser (these show in split screen and desktop
                    // windowing).
                    R.id.new_window_menu_id,
                    R.id.new_incognito_window_menu_id,
                    R.id.move_to_other_window_menu_id,
                    R.id.manage_all_windows_menu_id);

    /** Rows of the menu Bone drops everywhere to keep the menu lean and essential. */
    private static final Set<Integer> HIDDEN =
            Set.of(
                    // Secondary Chrome clutter: keep the menu to core browsing essentials.
                    R.id.offline_page_id,
                    R.id.all_bookmarks_menu_id,
                    R.id.recent_tabs_menu_id,
                    R.id.downloads_menu_id,
                    R.id.reader_mode_menu_id,
                    R.id.universal_install,
                    // In History and Privacy already; the menu is kept short.
                    R.id.quick_delete_menu_id,
                    // Chrome's help centre on support.google.com.
                    R.id.help_id,
                    R.id.help_parent_menu_id,
                    R.id.menu_item_content_filter_help_center_id,
                    R.id.report_issue_menu_id,
                    // Google servers or keys; most are already absent, kept out for good.
                    R.id.get_image_descriptions_id,
                    R.id.translate_id,
                    R.id.google_password_manager_menu_id,
                    R.id.ntp_customization_id);

    /**
     * Buttons of the icon row at the top, beside Bone's bar: back is the edge swipe, forward and
     * reload are on the bar.
     */
    private static final Set<Integer> HIDDEN_ICONS =
            Set.of(R.id.back_menu_id, R.id.forward_menu_id, R.id.reload_menu_id);

    /**
     * Drops Bone's hidden entries from a built menu, then the dividers left doubled or at an end.
     * {@code context} is the menu's activity: the bar's entries go only where Bone's bar is.
     */
    public static void filter(ModelList menu, Context context) {
        boolean bar = BoneBar.isInstalledIn(context);
        for (int i = menu.size() - 1; i >= 0; i--) {
            ListItem item = menu.get(i);
            int id = item.model.get(AppMenuItemProperties.MENU_ITEM_ID);
            if (HIDDEN.contains(id) || (bar && HIDDEN_WITH_BAR.contains(id))) {
                menu.removeAt(i);
                continue;
            }
            if (bar && id == R.id.icon_row_menu_id) {
                filterIcons(item);
                if (isEmptyRow(item)) menu.removeAt(i);
            }
        }
        for (int i = menu.size() - 1; i >= 0; i--) {
            boolean divider = isDivider(menu.get(i));
            boolean dividerAfter = i + 1 < menu.size() && isDivider(menu.get(i + 1));
            if (divider && (i == 0 || i == menu.size() - 1 || dividerAfter)) menu.removeAt(i);
        }
    }

    private static void filterIcons(ListItem row) {
        @Nullable ModelList icons = row.model.get(AppMenuItemProperties.ADDITIONAL_ICONS);
        if (icons == null) return;
        for (int i = icons.size() - 1; i >= 0; i--) {
            if (HIDDEN_ICONS.contains(
                    icons.get(i).model.get(AppMenuItemProperties.MENU_ITEM_ID))) {
                icons.removeAt(i);
            }
        }
    }

    /** An icon row left with no buttons would show as an empty strip. */
    private static boolean isEmptyRow(ListItem row) {
        @Nullable ModelList icons = row.model.get(AppMenuItemProperties.ADDITIONAL_ICONS);
        return icons != null && icons.size() == 0;
    }

    private static boolean isDivider(ListItem item) {
        return item.type == AppMenuHandler.AppMenuItemType.DIVIDER;
    }
}
