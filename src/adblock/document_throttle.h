// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_ADBLOCK_DOCUMENT_THROTTLE_H_
#define BONE_ADBLOCK_DOCUMENT_THROTTLE_H_

#include <string>

#include "base/memory/scoped_refptr.h"
#include "base/memory/weak_ptr.h"
#include "content/public/browser/navigation_throttle.h"

class GURL;
class HostContentSettingsMap;

namespace bone::adblock {

// Keeps a top-level page on a malware or phishing list (the lists marked
// "documents" in data/lists.json) from loading, and shows Bone's page saying
// so, with a way back. The URLLoaderFactory proxy never blocks a main frame
// (a blocked main frame would only show a bare network error), and redirects
// of a navigation are checked here too. Bone's stand-in for Safe Browsing,
// which Bone does not use.
class DocumentThrottle : public content::NavigationThrottle {
 public:
  DocumentThrottle(content::NavigationThrottleRegistry& registry,
                   scoped_refptr<HostContentSettingsMap> settings);
  ~DocumentThrottle() override;

  // content::NavigationThrottle:
  ThrottleCheckResult WillStartRequest() override;
  ThrottleCheckResult WillRedirectRequest() override;
  const char* GetNameForLogging() override;

  // The page shown instead of a blocked one. Public for tests.
  static std::string BlockPage(const GURL& url);

 private:
  ThrottleCheckResult Check();
  void OnChecked(const GURL& url, bool blocked);

  scoped_refptr<HostContentSettingsMap> settings_;
  base::WeakPtrFactory<DocumentThrottle> weak_factory_{this};
};

}  // namespace bone::adblock

#endif  // BONE_ADBLOCK_DOCUMENT_THROTTLE_H_
