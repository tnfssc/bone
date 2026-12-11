// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/adblock/document_throttle.h"

#include <utility>

#include "base/functional/bind.h"
#include "base/strings/escape.h"
#include "base/strings/strcat.h"
#include "base/task/sequenced_task_runner.h"
#include "bone/adblock/adblock_service.h"
#include "components/content_settings/core/browser/host_content_settings_map.h"
#include "components/content_settings/core/common/content_settings.h"
#include "components/content_settings/core/common/content_settings_types.h"
#include "content/public/browser/navigation_handle.h"
#include "net/base/net_errors.h"
#include "url/gurl.h"

namespace bone::adblock {

DocumentThrottle::DocumentThrottle(
    content::NavigationThrottleRegistry& registry,
    scoped_refptr<HostContentSettingsMap> settings)
    : content::NavigationThrottle(registry), settings_(std::move(settings)) {}

DocumentThrottle::~DocumentThrottle() = default;

content::NavigationThrottle::ThrottleCheckResult
DocumentThrottle::WillStartRequest() {
  return Check();
}

content::NavigationThrottle::ThrottleCheckResult
DocumentThrottle::WillRedirectRequest() {
  return Check();
}

const char* DocumentThrottle::GetNameForLogging() {
  return "BoneAdblockDocumentThrottle";
}

content::NavigationThrottle::ThrottleCheckResult DocumentThrottle::Check() {
  const GURL& url = navigation_handle()->GetURL();
  if (!url.SchemeIsHTTPOrHTTPS()) {
    return PROCEED;
  }
  // The site's "Intrusive ads" setting set to allow (Site controls) lets the
  // page through, as it lets its ads through.
  if (settings_ && settings_->GetContentSetting(url, GURL(),
                                                ContentSettingsType::ADS) ==
                       CONTENT_SETTING_ALLOW) {
    return PROCEED;
  }
  AdblockService& service = AdblockService::Get();
  service.task_runner()->PostTaskAndReplyWithResult(
      FROM_HERE,
      base::BindOnce(&AdblockService::MatchDocument, base::Unretained(&service),
                     url),
      base::BindOnce(&DocumentThrottle::OnChecked, weak_factory_.GetWeakPtr(),
                     url));
  return DEFER;
}

void DocumentThrottle::OnChecked(const GURL& url, bool blocked) {
  if (!blocked) {
    Resume();
    return;
  }
  CancelDeferredNavigation(
      {BLOCK_REQUEST, net::ERR_BLOCKED_BY_CLIENT, BlockPage(url)});
}

// static
std::string DocumentThrottle::BlockPage(const GURL& url) {
  std::string host = base::EscapeForHTML(url.host());
  return base::StrCat({
      R"(<!doctype html><html><head><meta charset="utf-8">)"
      R"(<meta name="viewport" content="width=device-width,initial-scale=1">)"
      R"(<title>Site blocked</title><style>)"
      R"(body{font:16px/1.5 system-ui,sans-serif;margin:0;padding:15vh 24px 24px;)"
      R"(color:#2a2520;background:#f4efe6})"
      R"(@media(prefers-color-scheme:dark){body{color:#e8dcc4;background:#1c1916}})"
      R"(h1{font-size:24px;line-height:1.25;margin:0 0 16px})"
      R"(.host{font-weight:600;word-break:break-all}p{margin:0 0 12px})"
      R"(.small{font-size:14px;opacity:.75;margin-top:32px})"
      R"(button{font:inherit;font-weight:600;color:#fff;background:#e8612d;)"
      R"(border:0;border-radius:24px;padding:12px 28px;margin-top:20px})"
      R"(</style></head><body><h1>Bone blocked this site</h1><p class="host">)",
      host,
      R"(</p><p>It is on a list of sites known to spread malware or to steal )"
      R"(passwords and card details, so Bone did not open it.</p>)"
      R"(<button id="back">Go back</button>)"
      R"(<p class="small">Lists: uBlock Origin badware risks, URLhaus. If you )"
      R"(are sure the site is safe: menu, Site controls, Permissions, turn on )"
      R"(Intrusive ads, then open it again.</p>)"
      R"(<script>document.getElementById("back").onclick=function(){)"
      R"(if(history.length>1)history.back();else window.close();};</script>)"
      R"(</body></html>)",
  });
}

}  // namespace bone::adblock
