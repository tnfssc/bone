// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/adblock/adblock_url_loader_factory.h"

#include <algorithm>
#include <string_view>
#include <utility>

#include "base/byte_size.h"
#include "base/containers/span.h"
#include "base/functional/bind.h"
#include "bone/adblock/adblock_service.h"
#include "bone/third_party/brave/adblock_stub_response/adblock_stub_response.h"
#include "components/content_settings/core/browser/host_content_settings_map.h"
#include "components/content_settings/core/common/content_settings.h"
#include "components/content_settings/core/common/content_settings_types.h"
#include "net/base/net_errors.h"
#include "services/network/public/cpp/resource_request.h"
#include "services/network/public/cpp/url_loader_completion_status.h"
#include "services/network/public/mojom/fetch_api.mojom-shared.h"
#include "services/network/public/mojom/url_loader.mojom.h"
#include "services/network/public/mojom/url_response_head.mojom.h"
#include "url/gurl.h"
#include "url/url_constants.h"

namespace bone::adblock {

namespace {

using network::mojom::RequestDestination;

// Maps the Fetch destination to adblock-rust's request types (the
// webRequest-style names uBO filter options are written against).
std::string_view RequestType(const network::ResourceRequest& request) {
  switch (request.destination) {
    case RequestDestination::kDocument:
      return "main_frame";
    case RequestDestination::kFrame:
    case RequestDestination::kIframe:
    case RequestDestination::kFencedframe:
      return "sub_frame";
    case RequestDestination::kScript:
    case RequestDestination::kWorker:
    case RequestDestination::kSharedWorker:
    case RequestDestination::kServiceWorker:
    case RequestDestination::kAudioWorklet:
    case RequestDestination::kPaintWorklet:
    case RequestDestination::kXslt:
      return "script";
    case RequestDestination::kStyle:
      return "stylesheet";
    case RequestDestination::kImage:
      return "image";
    case RequestDestination::kFont:
      return "font";
    case RequestDestination::kAudio:
    case RequestDestination::kVideo:
    case RequestDestination::kTrack:
      return "media";
    case RequestDestination::kObject:
    case RequestDestination::kEmbed:
      return "object";
    case RequestDestination::kReport:
      return "csp_report";
    case RequestDestination::kEmpty:
      // fetch()/XHR; sendBeacon and <a ping> are keepalive requests.
      return request.keepalive ? "ping" : "xhr";
    case RequestDestination::kJson:
      return "xhr";
    default:
      return "other";
  }
}

// Answers a blocked request with a `$redirect=` resource (a data: URL from
// adblock-rust) instead of an error, as uBO does, so that pages expecting
// e.g. Google's IMA SDK get its stub rather than a failed script.
void ServeStub(const std::string& data_url,
               const network::ResourceRequest& request,
               mojo::PendingReceiver<network::mojom::URLLoader> loader,
               mojo::PendingRemote<network::mojom::URLLoaderClient> client) {
  auto head = network::mojom::URLResponseHead::New();
  std::string body;
  brave_shields::MakeStubResponse(data_url, request, &head, &body);

  mojo::Remote<network::mojom::URLLoaderClient> client_remote(
      std::move(client));
  MojoCreateDataPipeOptions options;
  options.struct_size = sizeof(MojoCreateDataPipeOptions);
  options.flags = MOJO_CREATE_DATA_PIPE_FLAG_NONE;
  options.element_num_bytes = 1;
  options.capacity_num_bytes =
      std::max<uint32_t>(1u, static_cast<uint32_t>(body.size()));
  mojo::ScopedDataPipeProducerHandle producer;
  mojo::ScopedDataPipeConsumerHandle consumer;
  if (mojo::CreateDataPipe(&options, producer, consumer) != MOJO_RESULT_OK ||
      (!body.empty() &&
       producer->WriteAllData(base::as_byte_span(body)) != MOJO_RESULT_OK)) {
    client_remote->OnComplete(
        network::URLLoaderCompletionStatus(net::ERR_INSUFFICIENT_RESOURCES));
    return;
  }
  producer.reset();
  head->content_length = body.size();
  client_remote->OnReceiveResponse(std::move(head), std::move(consumer),
                                   std::nullopt);
  network::URLLoaderCompletionStatus status(net::OK);
  status.decoded_body_length = base::ByteSize(body.size());
  status.encoded_body_length = base::ByteSize(body.size());
  client_remote->OnComplete(status);
  // Both pipes close here, as network::URLLoader's do once it has completed
  // (it deletes itself after OnComplete): the client reads what was sent
  // before the close. Holding them until the client let go leaked one
  // holder per stub for a client that never did.
}

bool IsWebScheme(std::string_view scheme) {
  return scheme == url::kHttpsScheme || scheme == url::kHttpScheme ||
         scheme == url::kWssScheme || scheme == url::kWsScheme;
}

}  // namespace

FactoryContext::FactoryContext() = default;
FactoryContext::FactoryContext(FactoryContext&&) = default;
FactoryContext& FactoryContext::operator=(FactoryContext&&) = default;
FactoryContext::~FactoryContext() = default;

// static
void AdblockURLLoaderFactory::Create(
    FactoryContext context,
    mojo::PendingReceiver<network::mojom::URLLoaderFactory> receiver,
    mojo::PendingRemote<network::mojom::URLLoaderFactory> target) {
  AdblockService::Get().task_runner()->PostTask(
      FROM_HERE,
      base::BindOnce(
          [](FactoryContext context,
             mojo::PendingReceiver<network::mojom::URLLoaderFactory> receiver,
             mojo::PendingRemote<network::mojom::URLLoaderFactory> target) {
            // Owns itself; see OnDisconnect().
            new AdblockURLLoaderFactory(std::move(context), std::move(receiver),
                                        std::move(target));
          },
          std::move(context), std::move(receiver), std::move(target)));
}

AdblockURLLoaderFactory::AdblockURLLoaderFactory(
    FactoryContext context,
    mojo::PendingReceiver<network::mojom::URLLoaderFactory> receiver,
    mojo::PendingRemote<network::mojom::URLLoaderFactory> target)
    : context_(std::move(context)), target_(std::move(target)) {
  receivers_.Add(this, std::move(receiver));
  receivers_.set_disconnect_handler(base::BindRepeating(
      &AdblockURLLoaderFactory::OnDisconnect, base::Unretained(this)));
  target_.set_disconnect_handler(base::BindOnce(
      &AdblockURLLoaderFactory::OnDisconnect, base::Unretained(this)));
}

AdblockURLLoaderFactory::~AdblockURLLoaderFactory() = default;

void AdblockURLLoaderFactory::CreateLoaderAndStart(
    mojo::PendingReceiver<network::mojom::URLLoader> loader,
    int32_t request_id,
    uint32_t options,
    const network::ResourceRequest& request,
    mojo::PendingRemote<network::mojom::URLLoaderClient> client,
    const net::MutableNetworkTrafficAnnotationTag& traffic_annotation) {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  AdblockService::MatchResult match = Match(request);
  if (match.block) {
    if (!match.redirect.empty()) {
      ServeStub(match.redirect, request, std::move(loader), std::move(client));
      return;
    }
    // Collapse the element that asked for it (a blocked <img> or frame), so
    // it leaves no blank box behind; uBO does the same.
    network::URLLoaderCompletionStatus status(net::ERR_BLOCKED_BY_CLIENT);
    status.should_collapse_initiator = true;
    mojo::Remote<network::mojom::URLLoaderClient>(std::move(client))
        ->OnComplete(status);
    return;
  }
  target_->CreateLoaderAndStart(std::move(loader), request_id, options, request,
                                std::move(client), traffic_annotation);
}

void AdblockURLLoaderFactory::Clone(
    mojo::PendingReceiver<network::mojom::URLLoaderFactory> receiver) {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  receivers_.Add(this, std::move(receiver));
}

AdblockService::MatchResult AdblockURLLoaderFactory::Match(
    const network::ResourceRequest& request) {
  const AdblockService::MatchResult allow;
  if (!IsWebScheme(request.url.scheme())) {
    return allow;
  }
  const std::string_view type = RequestType(request);
  // Top-level documents are never blocked here: no "blocked page" yet.
  if (type == "main_frame") {
    return allow;
  }
  if (context_.is_navigation && type != "sub_frame") {
    return allow;
  }

  // The document (or worker) the request belongs to.
  std::optional<url::Origin> source = request.request_initiator;
  if (type == "sub_frame" && context_.parent_origin) {
    source = context_.parent_origin;
  }
  if (!source) {
    return allow;
  }
  const url::SchemeHostPort& source_tuple =
      source->GetTupleOrPrecursorTupleIfOpaque();
  // Browser UI, extensions and other internal pages are not filtered.
  if (!source_tuple.IsValid() || !IsWebScheme(source_tuple.scheme())) {
    return allow;
  }

  // Per-site off switch: Ads allowed for the top-level site.
  const url::Origin* top = nullptr;
  if (request.trusted_params &&
      request.trusted_params->isolation_info.top_frame_origin()) {
    top = &*request.trusted_params->isolation_info.top_frame_origin();
  } else if (context_.top_frame_origin) {
    top = &*context_.top_frame_origin;
  } else {
    top = &*source;
  }
  if (context_.settings) {
    const url::SchemeHostPort& top_tuple =
        top->GetTupleOrPrecursorTupleIfOpaque();
    // No site to look up: the global switch.
    ContentSetting setting =
        top_tuple.IsValid()
            ? context_.settings->GetContentSetting(top_tuple.GetURL(), GURL(),
                                                   ContentSettingsType::ADS)
            : context_.settings->GetDefaultContentSetting(
                  ContentSettingsType::ADS);
    if (setting == CONTENT_SETTING_ALLOW) {
      return allow;
    }
  }

  return AdblockService::Get().Match(request.url, type, *source,
                                     request.method);
}

void AdblockURLLoaderFactory::OnDisconnect() {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  if (!target_.is_connected() || receivers_.empty()) {
    delete this;
  }
}

}  // namespace bone::adblock
