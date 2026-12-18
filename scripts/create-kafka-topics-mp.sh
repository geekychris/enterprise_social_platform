#!/usr/bin/env bash
# Create WorkSphere's Kafka topics on the mp cluster's shared broker (the SaaS pack's Kafka in namespace saaspack).
# That broker has auto-create off (cloud-stack docs/SAAS_PACK.md), so a send to a missing topic blocks up to
# max.block.ms (60 s) and is then dropped, and the feed fan-out consumer (posts.created) never gets anything.
#
#   scripts/create-kafka-topics-mp.sh           # idempotent (--if-not-exists)
#   scripts/create-kafka-topics-mp.sh --check   # exit 1 if any topic is missing (deploy-mp.sh runs this)
#
# Topics, from the code (social-app):
#   EventPublisher        messages.sent, posts.created, reactions.added
#   EntityEventService    worksphere-entity-{users,posts,comments,reactions,messages,groups,pages,follows,memberships}
#   AnalyticsService      worksphere-feed-impressions, worksphere-user-interactions
# Settings follow the repo's generated scripts (create-topic-worksphere-*.sh): 4 partitions, replication 1,
# 30-day retention. Env: KAFKA_NAMESPACE (saaspack), KAFKA_DEPLOY (kafka).
set -euo pipefail
NS=${KAFKA_NAMESPACE:-saaspack}
DEPLOY=${KAFKA_DEPLOY:-kafka}
TOPICS=(
  messages.sent posts.created reactions.added
  worksphere-entity-users worksphere-entity-posts worksphere-entity-comments worksphere-entity-reactions
  worksphere-entity-messages worksphere-entity-groups worksphere-entity-pages worksphere-entity-follows
  worksphere-entity-memberships
  worksphere-feed-impressions worksphere-user-interactions
)
kt() { kubectl -n "$NS" exec "deploy/$DEPLOY" -- /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 "$@"; }

existing=$(kt --list)
missing=()
for t in "${TOPICS[@]}"; do grep -qx -- "$t" <<<"$existing" || missing+=("$t"); done

if [ "${1:-}" = --check ]; then
  [ ${#missing[@]} -eq 0 ] && exit 0
  echo "Kafka topics missing in $NS/$DEPLOY: ${missing[*]}; run scripts/create-kafka-topics-mp.sh" >&2
  exit 1
fi
[ $# -eq 0 ] || { echo "usage: $0 [--check]" >&2; exit 2; }
for t in "${missing[@]}"; do
  kt --create --if-not-exists --topic "$t" --partitions 4 --replication-factor 1 --config retention.ms=2592000000
done
echo "WorkSphere topics present in $NS/$DEPLOY: ${#TOPICS[@]} (created now: ${#missing[@]})"
