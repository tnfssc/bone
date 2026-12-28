// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/android/switcher/bone_switcher_scene_layer.h"

#include <algorithm>
#include <cmath>
#include <utility>

#include "cc/slim/layer.h"
#include "cc/slim/solid_color_layer.h"
#include "chrome/browser/android/compositor/layer/content_layer.h"
#include "chrome/browser/android/compositor/tab_content_manager.h"
#include "ui/gfx/geometry/point_f.h"
#include "ui/gfx/geometry/rounded_corners_f.h"
#include "ui/gfx/geometry/size.h"
#include "ui/gfx/geometry/transform.h"

// Must come after all headers that specialize FromJniType() / ToJniType().
#include "chrome/android/chrome_jni_headers/BoneSwitcherSceneLayer_jni.h"

using base::android::JavaRef;

namespace bone {

namespace {

// Returns the largest drawable layer bounds within `layer`'s visible subtree.
gfx::Size FindDrawableBounds(const cc::slim::Layer* layer) {
  if (!layer || layer->hide_layer_and_subtree() || layer->opacity() == 0.f) {
    return gfx::Size();
  }
  gfx::Size best;
  if (layer->draws_content() && !layer->bounds().IsEmpty()) {
    best = layer->bounds();
  }
  for (const auto& child : layer->children()) {
    gfx::Size sub = FindDrawableBounds(child.get());
    if (sub.Area64() > best.Area64()) {
      best = sub;
    }
  }
  return best;
}

}  // namespace

BoneSwitcherSceneLayer::Card::Card() = default;
BoneSwitcherSceneLayer::Card::Card(Card&&) = default;
BoneSwitcherSceneLayer::Card& BoneSwitcherSceneLayer::Card::operator=(Card&&) =
    default;
BoneSwitcherSceneLayer::Card::~Card() = default;

BoneSwitcherSceneLayer::BoneSwitcherSceneLayer(JNIEnv* env,
                                               const JavaRef<jobject>& jobj)
    : SceneLayer(env, jobj) {}

BoneSwitcherSceneLayer::~BoneSwitcherSceneLayer() = default;

void BoneSwitcherSceneLayer::SetTabContentManager(
    JNIEnv* env,
    const JavaRef<jobject>& jtab_content_manager) {
  tab_content_manager_ =
      android::TabContentManager::FromJavaObject(jtab_content_manager);
}

void BoneSwitcherSceneLayer::BeginFrame(JNIEnv* env,
                                        int32_t background_color) {
  background_color_ = static_cast<SkColor>(background_color);
  for (auto& [id, card] : cards_) {
    card.used = false;
  }
  // Cards are re-added in the order they are put, which is the drawing order.
  layer()->RemoveAllChildren();
}

void BoneSwitcherSceneLayer::PutCard(JNIEnv* env,
                                     int32_t tab_id,
                                     bool can_use_live_layer,
                                     bool has_content,
                                     int32_t card_color,
                                     float x,
                                     float y,
                                     float width,
                                     float height,
                                     float scale_x,
                                     float scale_y,
                                     float radius,
                                     float alpha,
                                     float dim_alpha) {
  if (!tab_content_manager_ || scale_x <= 0.f || scale_y <= 0.f) {
    return;
  }
  auto it = cards_.find(tab_id);
  if (it == cards_.end()) {
    Card card;
    card.clip = cc::slim::Layer::Create();
    card.clip->SetMasksToBounds(true);
    card.clip->SetTransformOrigin(gfx::PointF());
    card.fill = cc::slim::SolidColorLayer::Create();
    card.fill->SetIsDrawable(true);
    card.content = android::ContentLayer::Create(tab_content_manager_);
    card.dim = cc::slim::SolidColorLayer::Create();
    card.dim->SetIsDrawable(true);
    card.clip->AddChild(card.fill);
    card.clip->AddChild(card.content->layer());
    card.clip->AddChild(card.dim);
    it = cards_.emplace(tab_id, std::move(card)).first;
  }
  Card& card = it->second;
  card.used = true;

  gfx::Size bounds(static_cast<int>(width + 0.5f),
                   static_cast<int>(height + 0.5f));

  // ContentLayer asks TabContentManager for the static layer, which DCHECKs
  // unless the id was registered as visible; the layout says when it was not.
  scoped_refptr<cc::slim::Layer> live_layer;
  card.content->layer()->SetHideLayerAndSubtree(!has_content);
  if (has_content) {
    if (can_use_live_layer) {
      live_layer = tab_content_manager_->GetLiveLayer(tab_id);
    }
    card.content->SetProperties(tab_id, /*can_use_thumbnail=*/true, live_layer);
  }

  // Match card clip and content transforms to the actual drawable layer so no
  // background fill strip or fractional-scale AA white fringe can ever peek out
  // below a tab card (e.g. from ThumbnailLayer float-to-int truncation, nav-chin
  // deltas, or a light root background behind a dark webpage).
  gfx::Size clip_bounds = bounds;
  gfx::PointF content_pos(0.f, 0.f);
  gfx::Transform content_transform;
  bool content_covers_card = false;
  if (has_content && !bounds.IsEmpty()) {
    gfx::Size content_size = FindDrawableBounds(card.content->layer().get());
    bool using_live =
        live_layer && !FindDrawableBounds(live_layer.get()).IsEmpty();
    if (!content_size.IsEmpty()) {
      if (using_live) {
        if (content_size.height() < clip_bounds.height() &&
            content_size.height() >= clip_bounds.height() * 0.70f) {
          clip_bounds.set_height(content_size.height());
        }
        if (content_size.width() < clip_bounds.width() &&
            content_size.width() >= clip_bounds.width() * 0.85f) {
          clip_bounds.set_width(content_size.width());
        }
        content_covers_card = content_size.width() >= clip_bounds.width() &&
                              content_size.height() >= clip_bounds.height();
      } else {
        float sx =
            static_cast<float>(bounds.width()) / content_size.width();
        float sy =
            static_cast<float>(bounds.height()) / content_size.height();
        float cover = std::max(sx, sy);
        if (cover <= std::min(sx, sy) * 1.35f) {
          if (std::abs(cover - 1.f) > 0.0005f) {
            content_transform = gfx::Transform::MakeScale(cover, cover);
            float scaled_w = content_size.width() * cover;
            content_pos.set_x((bounds.width() - scaled_w) * 0.5f);
          }
          content_covers_card = true;
        } else {
          if (std::abs(sx - 1.f) > 0.0005f) {
            content_transform = gfx::Transform::MakeScale(sx, sx);
          }
          content_covers_card =
              (content_size.height() * sx) >= bounds.height();
        }
      }
    }
  }

  card.clip->SetPosition(gfx::PointF(x, y));
  card.clip->SetBounds(clip_bounds);
  // Strictly 2D scale (cc::slim::Layer::SetTransform CHECKs Is2dTransform()).
  card.clip->SetTransform(gfx::Transform::MakeScale(scale_x, scale_y));
  // Corner radii are in layer space, before the scale.
  float min_scale = std::max(0.01f, std::min(scale_x, scale_y));
  card.clip->SetRoundedCorner(gfx::RoundedCornersF(radius / min_scale));
  card.clip->SetOpacity(alpha);

  card.content->layer()->SetPosition(content_pos);
  card.content->layer()->SetTransformOrigin(gfx::PointF());
  card.content->layer()->SetTransform(content_transform);

  card.fill->SetBounds(clip_bounds);
  card.fill->SetHideLayerAndSubtree(content_covers_card);
  if (!content_covers_card) {
    card.fill->SetBackgroundColor(
        SkColor4f::FromColor(static_cast<SkColor>(card_color)));
  }

  float clamped_dim = std::clamp(dim_alpha, 0.f, 0.85f);
  card.dim->SetBounds(clip_bounds);
  card.dim->SetHideLayerAndSubtree(clamped_dim <= 0.001f);
  if (clamped_dim > 0.001f) {
    card.dim->SetBackgroundColor(SkColor4f{0.f, 0.f, 0.f, clamped_dim});
  }

  layer()->AddChild(card.clip);
}

void BoneSwitcherSceneLayer::EndFrame(JNIEnv* env) {
  base::EraseIf(cards_, [](const auto& entry) {
    if (entry.second.used) {
      return false;
    }
    entry.second.clip->RemoveFromParent();
    return true;
  });
}

bool BoneSwitcherSceneLayer::ShouldShowBackground() {
  return true;
}

SkColor BoneSwitcherSceneLayer::GetBackgroundColor() {
  return background_color_;
}

static int64_t JNI_BoneSwitcherSceneLayer_Init(JNIEnv* env,
                                               const JavaRef<jobject>& jobj) {
  // Binds to the Java object, which takes ownership.
  BoneSwitcherSceneLayer* scene_layer = new BoneSwitcherSceneLayer(env, jobj);
  return reinterpret_cast<intptr_t>(scene_layer);
}

}  // namespace bone

DEFINE_JNI(BoneSwitcherSceneLayer)
