// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/adblock/cosmetic_filters_host.h"

#include <memory>
#include <optional>
#include <string_view>
#include <utility>

#include "base/json/json_reader.h"
#include "base/logging.h"
#include "base/strings/strcat.h"
#include "base/strings/string_util.h"
#include "base/timer/elapsed_timer.h"
#include "base/values.h"
#include "bone/adblock/adblock_service.h"
#include "bone/third_party/brave/cosmetic_filters/scriptlet_constants.h"
#include "components/content_settings/core/browser/host_content_settings_map.h"
#include "components/content_settings/core/common/content_settings.h"
#include "components/content_settings/core/common/content_settings_types.h"
#include "mojo/public/cpp/bindings/self_owned_receiver.h"
#include "url/gurl.h"

namespace bone::adblock {

namespace {

// Lists are trusted, but a selector or declaration with a brace would end the
// rule it is pasted into and start another; drop those (adblock-rust's
// css-validation feature, which Bone does not build, would reject them too).
bool IsSafeCss(std::string_view css) {
  return !css.empty() && css.find_first_of("{}") == std::string_view::npos;
}

void AppendHideRule(std::string_view selector, std::string& css) {
  if (IsSafeCss(selector)) {
    base::StrAppend(&css, {selector, "{display:none!important}"});
  }
}

// adblock-rust's procedural filters are JSON objects
// {"selector": [{"type": ..., "arg": ...}, ...], "action": {...} | null}.
// The ones that are a plain CSS selector with a `:style()` action are just
// CSS: append them to `css` and return true. The rest need the page script.
bool AppendIfPlainStyle(std::string_view json, std::string& css) {
  std::optional<base::DictValue> filter =
      base::JSONReader::ReadDict(json, base::JSON_PARSE_RFC);
  if (!filter) {
    return false;
  }
  const base::ListValue* selector = filter->FindList("selector");
  const base::DictValue* action = filter->FindDict("action");
  if (!selector || selector->size() != 1 || !action) {
    return false;
  }
  const base::DictValue* op = (*selector)[0].GetIfDict();
  const std::string* op_type = op ? op->FindString("type") : nullptr;
  const std::string* op_arg = op ? op->FindString("arg") : nullptr;
  const std::string* action_type = action->FindString("type");
  const std::string* action_arg = action->FindString("arg");
  if (!op_type || *op_type != "css-selector" || !op_arg || !action_type ||
      *action_type != "style" || !action_arg) {
    return false;
  }
  if (IsSafeCss(*op_arg) && IsSafeCss(*action_arg)) {
    base::StrAppend(&css, {*op_arg, "{", *action_arg, "}"});
  }
  return true;
}

// Scriptlets from adblock-rust are bare statements that expect uBO's
// `scriptletGlobals`; run them in their own function scope.
std::string WrapScriptlets(std::string_view injected_script) {
  return base::StrCat(
      {"(function() {\n",
       cosmetic_filters::GetScriptletGlobalsScript(/*is_de_amp_enabled=*/false,
                                                   /*can_debug=*/false),
       "\n", injected_script, "\n})();"});
}

std::vector<std::string> StringList(const base::DictValue& dict,
                                    std::string_view key) {
  std::vector<std::string> out;
  if (const base::ListValue* list = dict.FindList(key)) {
    for (const base::Value& item : *list) {
      if (item.is_string()) {
        out.push_back(item.GetString());
      }
    }
  }
  return out;
}

}  // namespace

// static
void CosmeticFiltersHost::Bind(
    scoped_refptr<HostContentSettingsMap> settings,
    mojo::PendingReceiver<mojom::CosmeticFilters> receiver) {
  mojo::MakeSelfOwnedReceiver(
      std::make_unique<CosmeticFiltersHost>(std::move(settings)),
      std::move(receiver));
}

CosmeticFiltersHost::CosmeticFiltersHost(
    scoped_refptr<HostContentSettingsMap> settings)
    : settings_(std::move(settings)) {}

CosmeticFiltersHost::~CosmeticFiltersHost() = default;

void CosmeticFiltersHost::GetResources(const GURL& url,
                                       const GURL& top_frame_url,
                                       GetResourcesCallback callback) {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  base::ElapsedTimer timer;
  // The per-site and global switch: Ads allowed for the top-level site turns
  // cosmetic filtering and scriptlets off with the network blocking. A top
  // level with no site to look up (the renderer sends its opaque origin's
  // precursor, so only a non-web one) follows the global switch.
  if (!url.SchemeIsHTTPOrHTTPS() || AdsAllowed(top_frame_url)) {
    std::move(callback).Run(nullptr);
    return;
  }
  std::optional<std::string> json =
      AdblockService::Get().UrlCosmeticResources(url);
  std::optional<base::DictValue> dict =
      json ? base::JSONReader::ReadDict(*json, base::JSON_PARSE_RFC)
           : std::nullopt;
  if (!dict) {
    std::move(callback).Run(nullptr);
    return;
  }

  auto resources = mojom::CosmeticResources::New();
  std::string& css = resources->stylesheet;
  for (const std::string& selector : StringList(*dict, "hide_selectors")) {
    AppendHideRule(selector, css);
  }
  std::vector<std::string_view> procedural;
  const std::vector<std::string> actions =
      StringList(*dict, "procedural_actions");
  for (const std::string& action : actions) {
    if (!AppendIfPlainStyle(action, css)) {
      procedural.push_back(action);
    }
  }
  if (!procedural.empty()) {
    resources->procedural_filters =
        base::StrCat({"[", base::JoinString(procedural, ","), "]"});
  }
  if (const std::string* script = dict->FindString("injected_script");
      script && !script->empty()) {
    resources->scriptlets = WrapScriptlets(*script);
  }
  resources->generichide = dict->FindBool("generichide").value_or(false);
  resources->exceptions = StringList(*dict, "exceptions");

  VLOG(1) << "Bone adblock: cosmetic resources for " << url.host() << ": "
          << css.size() << " bytes css, " << resources->scriptlets.size()
          << " bytes scriptlets, " << procedural.size() << " procedural, "
          << timer.Elapsed().InMicroseconds() << " us";
  std::move(callback).Run(std::move(resources));
}

bool CosmeticFiltersHost::AdsAllowed(const GURL& top_frame_url) const {
  if (!settings_) {
    return false;
  }
  ContentSetting setting =
      top_frame_url.SchemeIsHTTPOrHTTPS()
          ? settings_->GetContentSetting(top_frame_url, GURL(),
                                         ContentSettingsType::ADS)
          : settings_->GetDefaultContentSetting(ContentSettingsType::ADS);
  return setting == CONTENT_SETTING_ALLOW;
}

void CosmeticFiltersHost::HiddenClassIdSelectors(
    const std::vector<std::string>& classes,
    const std::vector<std::string>& ids,
    const std::vector<std::string>& exceptions,
    HiddenClassIdSelectorsCallback callback) {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  // The renderer sends at most 1000 of each per query (CosmeticFilterAgent);
  // more is not answered, so a compromised one cannot make the engine walk
  // arbitrarily large lists.
  constexpr size_t kMaxNames = 1000;
  if (classes.size() > kMaxNames || ids.size() > kMaxNames ||
      exceptions.size() > 10 * kMaxNames) {
    std::move(callback).Run(std::string());
    return;
  }
  std::string css;
  for (const std::string& selector :
       AdblockService::Get().HiddenClassIdSelectors(classes, ids, exceptions)) {
    AppendHideRule(selector, css);
  }
  std::move(callback).Run(std::move(css));
}

}  // namespace bone::adblock
