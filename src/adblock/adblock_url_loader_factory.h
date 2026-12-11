// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_ADBLOCK_ADBLOCK_URL_LOADER_FACTORY_H_
#define BONE_ADBLOCK_ADBLOCK_URL_LOADER_FACTORY_H_

#include <optional>

#include "base/memory/scoped_refptr.h"
#include "base/sequence_checker.h"
#include "bone/adblock/adblock_service.h"
#include "mojo/public/cpp/bindings/pending_receiver.h"
#include "mojo/public/cpp/bindings/pending_remote.h"
#include "mojo/public/cpp/bindings/receiver_set.h"
#include "mojo/public/cpp/bindings/remote.h"
#include "services/network/public/mojom/url_loader_factory.mojom.h"
#include "url/origin.h"

class HostContentSettingsMap;

namespace bone::adblock {

// What a proxy knows about where its requests come from, captured on the UI
// thread when the factory is created.
struct FactoryContext {
  FactoryContext();
  FactoryContext(FactoryContext&&);
  FactoryContext& operator=(FactoryContext&&);
  ~FactoryContext();

  // True for the navigation factory: only sub-frame navigations are checked.
  bool is_navigation = false;
  // Top-level origin, for the per-site switch, when the factory has one.
  std::optional<url::Origin> top_frame_origin;
  // Parent document of a navigating sub-frame: the "source" of a sub_frame
  // request, as in uBO.
  std::optional<url::Origin> parent_origin;
  // The per-site switch (Site settings > Ads, ContentSettingsType::ADS).
  // Read on the engine sequence; HostContentSettingsMap allows that.
  scoped_refptr<HostContentSettingsMap> settings;
};

// URLLoaderFactory proxy that fails ad and tracker requests with
// net::ERR_BLOCKED_BY_CLIENT before they reach the network (or, for rules
// with a `$redirect=` resource, answers them with that neutered stub), and
// forwards the rest untouched. Lives on AdblockService's engine sequence
// (matching is a synchronous call there, no thread hop back), and deletes
// itself when its receivers or its target disconnect.
class AdblockURLLoaderFactory : public network::mojom::URLLoaderFactory {
 public:
  // Binds a proxy between `receiver` and `target` on the engine sequence.
  static void Create(
      FactoryContext context,
      mojo::PendingReceiver<network::mojom::URLLoaderFactory> receiver,
      mojo::PendingRemote<network::mojom::URLLoaderFactory> target);

  AdblockURLLoaderFactory(const AdblockURLLoaderFactory&) = delete;
  AdblockURLLoaderFactory& operator=(const AdblockURLLoaderFactory&) = delete;

  // network::mojom::URLLoaderFactory:
  void CreateLoaderAndStart(
      mojo::PendingReceiver<network::mojom::URLLoader> loader,
      int32_t request_id,
      uint32_t options,
      const network::ResourceRequest& request,
      mojo::PendingRemote<network::mojom::URLLoaderClient> client,
      const net::MutableNetworkTrafficAnnotationTag& traffic_annotation)
      override;
  void Clone(mojo::PendingReceiver<network::mojom::URLLoaderFactory> receiver)
      override;

 private:
  AdblockURLLoaderFactory(
      FactoryContext context,
      mojo::PendingReceiver<network::mojom::URLLoaderFactory> receiver,
      mojo::PendingRemote<network::mojom::URLLoaderFactory> target);
  ~AdblockURLLoaderFactory() override;

  AdblockService::MatchResult Match(const network::ResourceRequest& request);
  void OnDisconnect();

  const FactoryContext context_;
  mojo::ReceiverSet<network::mojom::URLLoaderFactory> receivers_;
  mojo::Remote<network::mojom::URLLoaderFactory> target_;

  SEQUENCE_CHECKER(sequence_checker_);
};

}  // namespace bone::adblock

#endif  // BONE_ADBLOCK_ADBLOCK_URL_LOADER_FACTORY_H_
