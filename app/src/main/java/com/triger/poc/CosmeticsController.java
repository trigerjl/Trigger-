package com.triger.poc;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;

/** Отображение, выбор и применение рамок и аватаров профиля. */
public final class CosmeticsController {

    public interface PreviewListener {
        void onPreviewRequested(String cosmeticId);
    }

    private View dialogContent;
    private PreviewListener previewListener;

    public void setPreviewListener(PreviewListener listener) {
        this.previewListener = listener;
    }

    public void showAchievementsDialog(Context context, View anchorView) {
        Context target = context != null ? context
                : anchorView == null ? null : anchorView.getContext();
        if (target == null) {
            return;
        }
        View content = LayoutInflater.from(target)
                .inflate(R.layout.dialog_cosmetics_shop, null);
        dialogContent = content;
        renderCosmeticAchievements(content, target);
        new AlertDialog.Builder(target)
                .setTitle(R.string.cosmetics_achievements)
                .setView(content)
                .setNegativeButton(R.string.action_close, null)
                .setOnDismissListener(d -> dialogContent = null)
                .show();
    }

    public void refreshAchievementsDialog() {
        if (dialogContent != null) {
            renderCosmeticAchievements(dialogContent, dialogContent.getContext());
        }
    }

    /**
     * Применяет выбранную косметику к переданным View. Если cosmeticId пуст,
     * применяется текущий образ профиля. Возвращает true, если аватар был
     * полностью отрисован контроллером.
     */
    public boolean applyCosmeticPreview(ImageView avatarView, ImageView frameView,
                                        String cosmeticId) {
        if (avatarView == null && frameView == null) {
            return false;
        }
        Context context = avatarView != null ? avatarView.getContext()
                : frameView.getContext();
        CosmeticManager.Item item = CosmeticManager.findItem(cosmeticId);
        String frameId = item != null && item.isFrame()
                ? item.id : CosmeticManager.getEquippedFrame(context);
        CosmeticManager.applyFrame(frameView, frameId);
        if (avatarView == null) {
            return false;
        }
        if (item != null && item.isAvatar()) {
            CosmeticManager.applyAvatar(avatarView, item.id);
            return true;
        }
        if (item == null) {
            Bitmap custom = AvatarStore.load(context);
            if (custom != null) {
                CosmeticManager.clearAvatarDecor(avatarView);
                avatarView.setImageBitmap(custom);
                return true;
            }
        }
        String avatarId = CosmeticManager.getEquippedAvatar(context);
        if (!TextUtils.isEmpty(avatarId)) {
            CosmeticManager.applyAvatar(avatarView, avatarId);
            return true;
        }
        CosmeticManager.clearAvatarDecor(avatarView);
        return false;
    }

    public void handleCosmeticClick(Context context, String cosmeticId) {
        CosmeticManager.Item item = CosmeticManager.findItem(cosmeticId);
        if (item == null || context == null) {
            return;
        }
        boolean equipped = item.isFrame()
                ? CosmeticManager.isFrameEquipped(context, item.id)
                : CosmeticManager.isAvatarEquipped(context, item.id);
        if (equipped) {
            return;
        }
        if (previewListener != null) {
            previewListener.onPreviewRequested(item.id);
            return;
        }
        Intent intent = new Intent(context, PreviewActivity.class);
        intent.putExtra(PreviewActivity.EXTRA_ITEM_ID, item.id);
        context.startActivity(intent);
    }

    private void renderCosmeticAchievements(View content, Context context) {
        if (content == null || context == null) {
            return;
        }
        LinearLayout container = content.findViewById(R.id.ll_cosmetics_items);
        if (container == null) {
            return;
        }
        TextView progressView = content.findViewById(R.id.tv_cosmetics_progress);
        TextView summaryView = content.findViewById(R.id.tv_cosmetics_summary);
        container.removeAllViews();

        int minedBlocks = KeyManager.getTotalBlocksSigned(context);
        CosmeticManager.checkUnlocks(context, minedBlocks,
                CosmeticManager.getMiningTimeMs(context));
        if (progressView != null) {
            progressView.setText(buildCosmeticsProgressText(context, minedBlocks));
        }
        if (summaryView != null) {
            summaryView.setText(buildAchievementsSummary(context));
        }

        List<CosmeticManager.Item> ordered = new ArrayList<>();
        List<CosmeticManager.Item> achievements = CosmeticManager.getAchievementItems();
        for (CosmeticManager.Item item : achievements) {
            if (CosmeticManager.hasItem(context, item.id)) {
                ordered.add(item);
            }
        }
        for (CosmeticManager.Item item : achievements) {
            if (!CosmeticManager.hasItem(context, item.id)) {
                ordered.add(item);
            }
        }

        LayoutInflater inflater = LayoutInflater.from(context);
        int iconSizePx = Math.round(42f
                * context.getResources().getDisplayMetrics().density);
        long miningTimeMs = CosmeticManager.getMiningTimeMs(context);
        for (CosmeticManager.Item item : ordered) {
            View row = inflater.inflate(R.layout.item_cosmetic, container, false);
            View icon = row.findViewById(R.id.fl_cosmetic_icon);
            ImageView iconImage = row.findViewById(R.id.iv_cosmetic_icon);
            ImageView iconFrame = row.findViewById(R.id.iv_cosmetic_frame);
            TextView name = row.findViewById(R.id.tv_cosmetic_name);
            TextView status = row.findViewById(R.id.tv_cosmetic_price);
            ProgressBar progress = row.findViewById(R.id.pb_cosmetic_progress);
            TextView progressText = row.findViewById(R.id.tv_cosmetic_progress);
            MaterialButton action = row.findViewById(R.id.btn_cosmetic_action);

            String itemName = context.getString(item.nameRes);
            name.setText(itemName);
            icon.setContentDescription(itemName);

            boolean unlocked = CosmeticManager.hasItem(context, item.id);
            if (item.isFrame()) {
                iconImage.setImageDrawable(null);
                iconImage.setBackgroundResource(0);
                iconImage.clearColorFilter();
                iconFrame.setImageDrawable(null);
                icon.setBackgroundResource(R.drawable.bg_cosmetic_disc);
                if (unlocked) {
                    CosmeticManager.applyFrame(iconFrame, item.id);
                } else {
                    icon.setForeground(CosmeticManager.createLockedDrawable(
                            context, item.id, iconSizePx));
                }
            } else if (unlocked) {
                icon.setForeground(null);
                CosmeticManager.applyAvatar(iconImage, item.id);
            } else {
                icon.setForeground(null);
                iconImage.setImageResource(CosmeticManager.avatarIconRes(item.id));
                iconImage.setColorFilter(CosmeticManager.LOCKED_TINT);
                iconImage.setBackground(CosmeticManager.createLockedDrawable(
                        context, item.id, iconSizePx));
                CosmeticManager.applyCircleClip(iconImage);
            }

            boolean equipped = item.isFrame()
                    ? CosmeticManager.isFrameEquipped(context, item.id)
                    : CosmeticManager.isAvatarEquipped(context, item.id);
            if (unlocked) {
                status.setText(R.string.cosmetics_unlocked);
                hideCosmeticProgress(status, progress, progressText);
            } else {
                showCosmeticProgress(context, item, minedBlocks, miningTimeMs,
                        status, progress, progressText);
            }

            if (equipped) {
                action.setText(R.string.cosmetics_equipped);
                action.setEnabled(false);
            } else {
                action.setText(R.string.cosmetics_try_on);
                action.setEnabled(true);
                action.setOnClickListener(v -> handleCosmeticClick(context, item.id));
            }
            container.addView(row);
        }
    }

    private String buildAchievementsSummary(Context context) {
        return context.getString(DeviceIdentity.isStrongBoxBacked(context)
                ? R.string.device_strongbox_available
                : R.string.device_strongbox_unavailable);
    }

    private String buildCosmeticsProgressText(Context context, int minedBlocks) {
        CosmeticManager.Item next = CosmeticManager.getNextBlockMilestone(minedBlocks);
        if (next == null) {
            return context.getString(R.string.cosmetics_progress_all_blocks, minedBlocks);
        }
        int goalRes = next.goalNameRes != 0 ? next.goalNameRes : next.nameRes;
        return context.getString(R.string.cosmetics_progress_blocks, minedBlocks,
                next.blocksRequired, context.getString(goalRes));
    }

    private void showCosmeticProgress(Context context, CosmeticManager.Item item,
                                      int minedBlocks, long miningTimeMs, TextView status,
                                      ProgressBar progress, TextView progressText) {
        long current;
        long required;
        if (item.blocksRequired > 0) {
            current = Math.max(0, minedBlocks);
            required = item.blocksRequired;
        } else if (item.miningTimeRequiredMs > 0) {
            current = Math.max(0L, miningTimeMs) / CosmeticManager.ONE_HOUR_MS;
            required = item.miningTimeRequiredMs / CosmeticManager.ONE_HOUR_MS;
        } else {
            current = 0;
            required = 0;
        }
        if (status != null) {
            status.setVisibility(View.GONE);
        }
        if (progressText != null) {
            progressText.setText(context.getString(R.string.achievement_progress,
                    (int) Math.min(current, Integer.MAX_VALUE),
                    (int) Math.min(required, Integer.MAX_VALUE)));
            progressText.setVisibility(View.VISIBLE);
        }
        if (progress != null) {
            if (required <= 0) {
                progress.setProgress(0);
            } else {
                int percent = (int) Math.min(100L, current * 100L / required);
                progress.setProgress(percent);
            }
            progress.setVisibility(View.VISIBLE);
        }
    }

    private void hideCosmeticProgress(TextView status, ProgressBar progress,
                                      TextView progressText) {
        if (status != null) {
            status.setVisibility(View.VISIBLE);
        }
        if (progress != null) {
            progress.setVisibility(View.GONE);
        }
        if (progressText != null) {
            progressText.setVisibility(View.GONE);
        }
    }
}
