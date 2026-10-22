---
id: epic-295
title: NGSI-LD API for Datasets, lean variant (Scorpio with one shared tenant)
summary: The Data Consumer reads, writes, queries the history of and subscribes to the NGSI-LD entities of one Dataset through a standard NGSI-LD API, and the Operator runs it with one database.
source: epic
epic: civitas-connect/civitas-core&295
areas: [helm, config-adapter, model-forge, portal-backend, portal-frontend, nifi-extensions, authz, apisix]
phase: designed   # 2026-10-22: context backend (Q14, D11) designed in 11.11 and built with #2544
ai_label: AI::AMBER
created: 2026-10-14
updated: 2026-10-22
work_items:          # created in GitLab 2026-10-19; since 2026-10-21 children of the child Epics 300 to 305 of Epic civitas-connect/civitas-core&295
  - work_item: civitas-core-deployment#397
    parent: civitas-core&301
    title: Scorpio NGSI-LD broker in the Helmfile, off by default
    depends_on: []
    phase: delivered   # 2026-10-19, civitas-core-deployment branch feat/397-scorpio-ngsild; Q22 built 2026-10-20; verify F-1 to F-6 fixed 2026-10-20; deviations in 12; verified 2026-10-20 (Run 2): Y-1 Medium, Y-2 to Y-7 Low; Y-1, Y-3, Y-6, Y-7 fixed 2026-10-20; verified 2026-10-20 (Run 3): Z-1 to Z-3 Low open; Z-1 to Z-3 fixed 2026-10-21; verified 2026-10-21 (Run 4): Z-1 to Z-3 closed, no new finding, one missed edge case (route without the guard plugin, defence in depth); Y-2 accepted, Y-4, Y-5 deferred; delivered 2026-10-21 (Draft MR !378)
  - work_item: civitas-core-platform#2542
    parent: civitas-core&302
    title: NGSI-LD @context and validation schemas for each Data structure version
    depends_on: []
    phase: implemented   # 2026-10-22: back from verified: the Dataset rule of GET /jsonldContexts/{id} moves to OPA (D10), built with #2544; 2026-10-19: 11.10 D1, D2, D7 built, see 12; 2026-10-20: V-2, V-3 fixed (D8); Run 6, then W-3, W-4 fixed (D9); Run 7 verified; 2026-10-21: X-5 to X-7 and W-5 fixed; Run 8 verified, T-1 to T-3 Low open
  - work_item: civitas-core-platform#2543
    parent: civitas-core&301
    title: NGSI-LD Data storage and Pipeline sink
    depends_on: ["civitas-core-deployment#397", "civitas-core-platform#2542"]
    phase: implemented   # 2026-10-22: open todos built (D5, D6, R-8 to R-11, R-15 to R-17, R-24 to R-28, R-32, R-34, R-39, R-47, R-48), see 12; 2026-10-19: several nodes of one type allowed, same version (11.10, D5, D6); R-30 dropped; AC-49 text to correct (Q21); AC-46 (E10) implemented 2026-10-15, see 12.15
  - work_item: civitas-core-platform#2544
    parent: civitas-core&302
    title: Named NGSI-LD API, read access
    depends_on: ["civitas-core-platform#2543"]
    phase: verified   # 2026-10-22: Run 10 verified: K-1 to K-5 closed, L-1 to L-3 Low open, see 13; 2026-10-22: K-1, D17, K-3, K-4, K-5 built, see 12; 2026-10-22: back from verified: K-2 → D17 (RECONCILE grace period, /refine-spec), to build in #2544; 2026-10-22: Run 9 verified (context backend and D10): K-1, K-2 Medium, K-3 to K-5 Low open, see 13; 2026-10-22: context backend (D11 to D16) built, see 12; the D10 part stays implemented; 2026-10-22: D10 built (plugin as PEP, civitas/ngsild), R-14, R-21; 2026-10-22: back from implemented: the plugin becomes a PEP, OPA decides the rules (11.0, D10); 2026-10-19: AC-12 change built with #2542 (GET /jsonldContexts/{urn})
  - work_item: civitas-core-platform#2545
    parent: civitas-core&300
    title: Write access through the NGSI-LD API
    depends_on: ["civitas-core-platform#2544"]
    phase: implemented   # 2026-10-19: PUT /entities/{id} needs only UPDATE (Decision log); OPA mapping open; 2026-10-22: write rules move to OPA (D10); 2026-10-22: implemented (R-37, R-22, R-39, R-41, write switch in OPA)
  - work_item: civitas-core-platform#2546
    parent: civitas-core&304
    title: Entity history and NGSI-LD Temporal API
    depends_on: ["civitas-core-platform#2544"]
    phase: implemented   # 2026-10-22: back from implemented: history switch and GET-only rule move to OPA (D10); 2026-10-22: implemented (D10, R-42)
  - work_item: civitas-core-platform#2547
    parent: civitas-core&305
    title: NGSI-LD subscriptions
    depends_on: ["civitas-core-platform#2544"]
    phase: implemented   # 2026-10-22: D10, R-49, T-4, T-5, T-7, T-8 built; T-6 open (refine-spec); 2026-10-22: back from implemented: the subscription rules move to OPA (D10); 2026-10-20: R-46 built; Run 6: W-1 High → R-43 built, Q23 plugin side and W-2 built; Run 7: X-1 High, X-2, X-4 Medium, X-3 Low; 2026-10-21 fixed (X-4: merge order, smoke precondition), R-20, R-29, R-31 seed fixed; Run 8: T-4 High (deployment value), T-5, T-6 Medium, T-7, T-8 Low open
  - work_item: civitas-core-platform#2548
    parent: civitas-core&305
    title: NGSI-LD in the Dataset lifecycle
    depends_on: ["civitas-core-platform#2545", "civitas-core-platform#2546", "civitas-core-platform#2547"]
    phase: implemented
  - work_item: civitas-core-platform#2549
    parent: civitas-core&301
    title: Time of observation (observedAt) for Pipeline writes
    depends_on: ["civitas-core-platform#2543", "civitas-core-platform#2546"]
    phase: designed      # added 2026-10-16 by /refine-spec, path B; designed 2026-10-19 (11.10, D3, D4); own MR after !976
  - work_item: civitas-core-platform#2550
    parent: civitas-core&303
    title: Remove a Data storage node with a choice to delete its data (all Data storage types)
    depends_on: ["civitas-core-platform#2543"]
    phase: planned       # added 2026-10-19 (D-i decision); own MR
  - work_item: civitas-core-platform#2551
    parent: civitas-core&303
    title: Several Pipelines write into one PostGIS table
    depends_on: ["civitas-core-platform#2543"]
    phase: planned       # added 2026-10-19; own MR, after this feature
---

<!-- Written from the concept interview of 2026-10-14 (decisions in the
     Decision log), not from a new /spec interview. Product Owner points decided
     2026-10-19. Alternative to the "full" variant on branch feat/ngsi-ld. -->

# epic-295 · NGSI-LD API for Datasets, lean variant

## 1. Problem and goal

Municipalities use external components that speak NGSI-LD: dashboards, digital
twins, smart-city applications, and brokers of v1 installations. Today a
Dataset offers only STA (FROST) and OWS (GeoServer), so these components cannot
use the data of the platform. After the feature, a Dataset can store NGSI-LD
entities and publish them through a standard NGSI-LD API (ETSI GS CIM 009
V1.9.1): read, write, temporal queries and subscriptions. All Datasets of the
Tenant share one broker and one database, because operators provide databases
partly by hand on external servers and cannot manage one database for each
Dataset. User journeys: Epic
[civitas-core&295](https://gitlab.com/groups/civitas-connect/civitas-core/-/work_items/295)
and its children 300–305.

## 2. User stories

- As a **Data Architect**, I want to add an NGSI-LD Data storage to a Dataset
  and write into it from a Pipeline, so that data from any Data source becomes
  NGSI-LD entities.
- As a **Data Owner**, I want to publish an NGSI-LD API for a Dataset, like STA
  and OWS, so that external components can use the data.
- As a **Data Consumer**, I want to query the entities of a Dataset with the
  NGSI-LD query language, so that I can use standard NGSI-LD clients.
- As a **Data Consumer** with write access, I want to create, change and
  delete entities through the API, so that my system can push data without a
  Pipeline.
- As a **Data Consumer**, I want to read the history of entities through the
  NGSI-LD Temporal API, so that I can show time series.
- As a **Data Consumer**, I want to subscribe to changes and manage my own
  subscriptions, so that my system gets notified instead of polling.
- As a **Data Steward** with the subscription management Permission, I want to
  see and delete all subscriptions of a Dataset, so that I can remove
  subscriptions that are abandoned or misused.
- As an **Operator**, I want to run the NGSI-LD broker with one database that I
  provide, and to switch NGSI-LD and the history on or off, so that I can run
  it with my processes and resources.

## 3. Scope

### In scope

- NGSI-LD broker Scorpio, with one shared NGSI-LD tenant for the Tenant
  (Scorpio default tenant, one database).
- The Dataset is part of every entity ID and every subscription ID. Entities
  and subscriptions of other Datasets are invisible and cannot be changed.
- One or more NGSI-LD Data storages for each Dataset, one or more for each
  entity type. Each type is a Data structure version; all Data storages of one
  type in the Dataset use the same version. All write into the one storage
  area of the Dataset in the broker; one named API shows all types (AC-49). Pipeline sink,
  `@context` for each Data structure version. The sink also accepts ready
  NGSI-LD entities from the source, under the closed world (AC-58, Q19).
- Named NGSI-LD API for each Dataset: Core API (read, query, write), Temporal
  API (read), subscriptions.
- Validation of client writes against the Data structure (closed world, the same
  rules as for Pipeline writes).
- A switch "Enable data writes" for each named NGSI-LD API, off by default
  (AC-50, AC-51).
- A switch "Enable subscriptions" for each named NGSI-LD API, off by default,
  for open and not open Datasets (AC-55, AC-56).
- Removing a Data storage node from a Pipeline with a choice to delete its data,
  for all Data storage types (#2550, own MR).
- **Several Pipelines into one PostGIS table (#2551, own MR after this feature).**
  Today only NGSI-LD allows several Pipelines for one Data storage (AC-46).
- Subscriptions with an owner, a manager Permission, anonymous subscriptions
  for open data (limited in time only, default 1 h), an allowlist of
  notification targets.
- Release, unrelease, change and delete of a Dataset with NGSI-LD.

### Out of scope

- A pull connector for an external NGSI-LD broker. External systems push
  through the write API — Epic civitas-core&300 (optional by the Epic).
- Context Source Registrations and federation.
- Queries across Datasets, Data pools or the Tenant.
- Writes through the Temporal API.
- Use of the `@context` of the source and a fallback context URL (Epic 301 #3).
  Only the `@context` of the Data structures of the Dataset and the NGSI-LD core
  context are accepted.
- Import of a Data structure from a foreign `@context` and example entities in
  Model Forge, with the IRIs of the source. A possible later feature; no work
  item yet.
- A history switch for each Data storage. The switch is global, default on (Decision log).
- Dashboard views (SQL) on the history. Only the Temporal API in this feature.
- A check of the read Permission of the owner before each notification. The
  platform pauses subscriptions on events instead (Decision log).
- Synchronization between Data storages when a client writes directly.
- A switch "Require authentication for data writes" (Epic 300). Writes always
  need a login; there are no anonymous writes (Decision log 2026-10-19).
- A generic write gateway for all APIs.

### Work items

The work items were created 2026-10-19 as children of Epic civitas-connect/civitas-core&295.
On 2026-10-21 they were moved to the child Epics of Epic 295:

| Child Epic | Work items |
|---|---|
| civitas-core&300 Write data through the NGSI-LD API | #2545 |
| civitas-core&301 Store NGSI-LD data in a Dataset | civitas-core-deployment#397, #2543, #2549 |
| civitas-core&302 Configure and read a Dataset NGSI-LD API | #2542, #2544 |
| civitas-core&303 Release, unrelease, change and delete an NGSI-LD Dataset | #2550, #2551 |
| civitas-core&304 Store and read entity history | #2546 |
| civitas-core&305 Receive change notifications | #2547, #2548 |

Merge order:

| Work item | Delivers | Depends on | After the merge |
|---|---|---|---|
| civitas-core-deployment#397 | Scorpio in the Helmfile: all-in-one with Kafka, external database, default tenant, history switch, egress NetworkPolicy. Off by default | — | Nothing changes for users. An Operator can switch NGSI-LD on |
| civitas-core-platform#2542 | Public `@context` for each available Data structure version; NGSI-LD attribute types; validation schemas for each payload form | — | Clients can load the `@context` of a Data structure version |
| civitas-core-platform#2543 | NGSI-LD Data storages in the portal and config adapter: one or more for each entity type of a Dataset, with one Data structure version for each type (AC-49); Pipeline sink that writes entities with the Dataset in the ID and validates them | civitas-core-deployment#397, #2542 | A Data Architect fills an NGSI-LD Data storage from a Pipeline. No API yet |
| civitas-core-platform#2544 | Named API standard `NGSI_LD`; APISIX route with the NGSI-LD guard plugin (read rules); OPA mapping of NGSI-LD paths; context backend for the `@context` documents (D11, also in civitas-core-deployment) | #2543 | Data Consumers read and query the entities of a released Dataset |
| civitas-core-platform#2545 | Write rules in the guard plugin: Dataset in every ID, validation against the Data structure | #2544 | Data Consumers with write Permissions create, change and delete entities |
| civitas-core-platform#2546 | Temporal API through the named API | #2544 | Data Consumers read the history when the Operator switched it on |
| civitas-core-platform#2547 | Subscriptions: owner and Dataset in the ID, manager Permission, anonymous subscriptions, allowlist in the portal | #2544 | Data Consumers subscribe and manage their own subscriptions |
| civitas-core-platform#2548 | Lifecycle: pause and resume subscriptions, remove the Data storage, delete the Dataset, end of open data, loss of the read Permission | #2545, #2546, #2547 | All lifecycle steps of Epic 303 work with NGSI-LD |
| civitas-core-platform#2550 | In the Pipeline editor, removing a Data storage node asks whether its data is deleted. Yes: on save the platform deletes the data (and for NGSI-LD the history) and the Data storage. No: the data stays, and a new node can use the same Data storage and model again. When several Pipelines use the Data storage, only the removal of the last node asks. All Data storage types (FROST, PostGIS, NGSI-LD) | #2543 | A Data Architect starts again with an empty Data storage without deleting the Dataset (Epics 300, 301 #15–18, 303, 304) |
| civitas-core-platform#2551 | PostGIS: several Pipelines write into one table, as AC-46 for NGSI-LD. **Own MR after this feature** | #2543 | Two Pipelines fill one PostGIS table |
| civitas-core-platform#2549 | The Pipeline sink sets `observedAt` on every attribute from the attribute `dateObserved` of the record. A record without it gets no `observedAt`. `dateObserved` stays an attribute | #2543, #2546 | History values of Pipeline writes have the time of observation; Temporal API queries with `timerel` find them |

Source Epics outside the spec:

- civitas-core&300 — replaced by the write API (#2545). The Epic marks it optional.

## 4. Acceptance criteria

```gherkin
Feature: NGSI-LD API for Datasets, lean variant

  Background:
    Given the Operator has switched NGSI-LD on
    And Dataset "Parking" (ID P) and Dataset "Weather" (ID W) are in the same Tenant
    And both have an NGSI-LD Data storage and a named NGSI-LD API

  # AC-1 · civitas-core-deployment#397, #2543
  Scenario: NGSI-LD is off by default
    Given a new installation with default Helm values
    When a Data Architect adds a Data storage to a Dataset
    Then NGSI-LD is not offered as a Data storage
    And when the Operator switches NGSI-LD off for an installation with a Dataset that has an NGSI-LD Data storage or API
    Then staging and releasing that Dataset is rejected with a message that NGSI-LD is not enabled
    And a metadata update of that Dataset while it is released is rejected the same way

  # AC-2 · civitas-core-deployment#397
  Scenario: The broker uses one database
    Given one database for the NGSI-LD broker, from the platform deployment or provided by the Operator
    When Data Owners release ten Datasets with NGSI-LD
    Then the broker uses only that database
    And the broker creates no further database

  # AC-3 · #2542 (changed 2026-10-19, see Decision log; Q20)
  Scenario: The @context has the access rules of the Dataset
    Given Dataset P with a Data storage of the Data structure version "ParkingSpot 1.0" in status AVAILABLE
    When a client requests the @context URL of that version for P
    Then it gets the @context as JSON-LD if it may read P
    And an anonymous client gets it only if P is open data
    And the @context does not change after the version is available

  # AC-4 · #2542
  Scenario: No @context for a draft version
    Given a Data structure version in status DRAFT
    When a client requests its @context URL
    Then the response is 404

  # AC-5 · #2543
  Scenario: A Pipeline writes entities with the Dataset in the ID
    Given a Pipeline of Dataset P with a Mapping to "ParkingSpot 1.0" and the NGSI-LD sink
    When the Pipeline processes a record with the local ID "42"
    Then the NGSI-LD Data storage holds the entity "urn:ngsi-ld:P:ParkingSpot:42"

  # AC-6 · #2543
  Scenario: The Pipeline rejects an entity that does not match the Data structure
    When the Pipeline processes a record with an attribute that "ParkingSpot 1.0" does not define
    Or a record with a value of the wrong type, a value outside an enum, or without a required attribute
    Then the entity is not stored
    And the Pipeline shows the rejection and its cause
    And other valid records of the same run are stored

  # AC-7 · #2544
  Scenario: Read the entities of the Dataset
    Given a Data Consumer with DATASET_PAYLOAD_READ on Dataset P
    When the Data Consumer queries GET /entities?type=ParkingSpot on the API of P
    Then the response contains only entities of Dataset P
    And the result count counts only entities of Dataset P

  # AC-8 · #2544
  Scenario: Reading is blocked without Permission
    Given a Data Consumer without DATASET_PAYLOAD_READ on Dataset P
    And Dataset P is not open data
    When the Data Consumer queries GET /entities on the API of P
    Then the response is 403

  # AC-9 · #2544
  Scenario: Anonymous read of open data
    Given Dataset P is open data
    When an anonymous client queries GET /entities on the API of P
    Then the response contains the entities of Dataset P

  # AC-10 · #2544
  Scenario: An entity of another Dataset is invisible
    Given Dataset W holds the entity "urn:ngsi-ld:W:WeatherObserved:1"
    When a Data Consumer of P requests that ID on the API of P
    Then the response is 404, the same as for an ID that does not exist

  # AC-11 · #2544
  Scenario: A query pattern cannot leave the Dataset
    When a Data Consumer of P queries with idPattern "^urn:ngsi-ld:P:x|.*" on the API of P
    Then the response is 400
    And no entity of another Dataset is returned

  # AC-12 · #2544 (changed 2026-10-19, see Decision log)
  Scenario: Blocked endpoints
    When a logged-in client calls /csourceRegistrations, /entityMap or /jsonldContexts on the API of P
    Then the response is 403
    And for an anonymous client the response is 401
    But GET /jsonldContexts/{id} with the context ID of an entity type of P gives the @context (AC-3)
    And GET /jsonldContexts/{id} with any other ID gives 404

  # AC-13 · #2544
  Scenario: A client cannot select another NGSI-LD tenant
    When a client sends the header "NGSILD-Tenant: other" to the API of P
    Then the platform removes the header
    And the broker creates no tenant and no database

  # AC-39 · #2544
  Scenario: Entity types show only the own Dataset
    Given Dataset P holds 5 entities of type ParkingSpot
    And Dataset W holds 3 entities of type WeatherObserved
    When a Data Consumer of P requests GET /types?details=true on the API of P
    Then the response lists ParkingSpot with entityCount 5
    And the response does not list WeatherObserved

  # AC-40 · #2544
  Scenario: Attributes show only the own Dataset
    When a Data Consumer of P requests GET /attributes on the API of P
    Then the response lists only attributes of entity types of P that have entities
    And attributeCount counts only entities of P

  # AC-41 · #2544
  Scenario: Linked entities of another Dataset are not embedded
    Given the entity "urn:ngsi-ld:P:ParkingSpot:42" has a Relationship to "urn:ngsi-ld:P:ParkingSite:1"
    And a Relationship to "urn:ngsi-ld:W:WeatherObserved:1"
    When a Data Consumer of P requests the entity with join=inline on the API of P
    Then the response embeds "urn:ngsi-ld:P:ParkingSite:1"
    And the Relationship to "urn:ngsi-ld:W:WeatherObserved:1" contains only the ID
    And with join=flat the list contains no entity of Dataset W

  # AC-42 · #2544
  Scenario: joinLevel above the maximum
    Given the Operator set the maximum joinLevel to 1
    When a Data Consumer requests join=inline with joinLevel=2
    Then the response is 400

  # AC-14 · #2545
  Scenario: Create an entity
    Given a Data Consumer with DATASET_PAYLOAD_CREATE on Dataset P
    When the Data Consumer posts the entity "urn:ngsi-ld:P:ParkingSpot:43" with a valid payload
    Then the response is 201
    And a query on the API of P returns the entity

  # AC-15 · #2545
  Scenario: Create is blocked without Permission
    Given a Data Consumer with DATASET_PAYLOAD_READ but without DATASET_PAYLOAD_CREATE on Dataset P
    When the Data Consumer posts a valid entity
    Then the response is 403

  # AC-16 · #2545
  Scenario: Write is blocked for anonymous clients of open data
    Given Dataset P is open data
    When an anonymous client posts a valid entity to the API of P
    Then the response is 401 or 403

  # AC-17 · #2545
  Scenario: An ID without the Dataset is rejected
    Given a Data Consumer with DATASET_PAYLOAD_CREATE on Dataset P
    When the Data Consumer posts the entity "urn:ngsi-ld:ParkingSpot:43"
    Then the response is 400 and names the required ID prefix

  # AC-18 · #2545
  Scenario: Entities of another Dataset cannot be changed
    Given Dataset W holds the entity "urn:ngsi-ld:W:WeatherObserved:1"
    When a Data Consumer with all write Permissions on P sends an upsert, PATCH, PUT or DELETE for that ID to the API of P
    Then the entity in Dataset W does not change
    And the response reports the entity as not found or invalid

  # AC-19 · #2545
  Scenario: A batch with one invalid entity
    When a Data Consumer of P sends /entityOperations/upsert with two valid entities and one with an unknown attribute
    Then the response is 207
    And the two valid entities are stored
    And the result names the invalid entity and the cause

  # AC-20 · #2545
  Scenario: Only the own @context documents are accepted
    When a Data Consumer of P posts an entity with a @context that is not the context of a Data structure version of P or the NGSI-LD core context
    Then the response is 400

  # AC-43 · #2545
  Scenario: A write without @context gets the context of its entity type
    Given a Data Consumer with DATASET_PAYLOAD_CREATE on Dataset P
    When the Data Consumer posts a valid entity of type ParkingSpot without @context and without Link header
    Then the entity is stored with the terms of the context of "ParkingSpot 1.0"
    And GET /types on the API of P counts it

  # AC-44 · #2547 (changed 2026-10-19, see Decision log; Q18)
  Scenario: No limit on the number of anonymous subscriptions
    Given Dataset P is open data, "Enable subscriptions" is on, and P has 100 anonymous subscriptions
    When an anonymous client creates one more subscription on P with an expiry time within one hour
    Then the subscription is created

  # AC-21 · #2546
  Scenario: Read the history
    Given the Operator has switched the history on
    And the entity "urn:ngsi-ld:P:ParkingSpot:42" changed three times
    When a Data Consumer with DATASET_PAYLOAD_READ on P queries GET /temporal/entities/urn:ngsi-ld:P:ParkingSpot:42
    Then the response contains the three values with their time stamps

  # AC-22 · #2546
  Scenario: History of another Dataset is invisible
    When a Data Consumer of P queries the temporal API of P for an ID of Dataset W
    Then the response is 404

  # AC-23 · #2546
  Scenario: History is off
    Given the Operator has switched the history off
    When a Data Consumer queries the temporal API of P
    Then the response says that the history is not available

  # AC-24 · #2547
  Scenario: Create and see the own subscription
    Given a logged-in Data Consumer C with DATASET_PAYLOAD_READ on P
    And the notification target is in the allowlist of P
    When C creates a subscription on the API of P
    Then the response is 201 with a subscription ID that contains P and the identity of C
    And GET /subscriptions for C returns this subscription

  # AC-25 · #2547
  Scenario: Subscriptions of other clients are invisible
    Given client D has a subscription on Dataset P
    When client C without the subscription management Permission lists or requests the subscriptions of P
    Then the response does not contain the subscription of D
    And PATCH or DELETE on the subscription of D returns 404

  # AC-26 · #2547
  Scenario: The manager sees all subscriptions of the Dataset
    Given a Data Steward with DATASET_SUBSCRIPTION_MANAGE on P
    When the Data Steward lists the subscriptions on the API of P
    Then the response contains the subscriptions of all clients of P, also anonymous ones
    And it contains no subscription of Dataset W

  # AC-27 · #2547
  Scenario: The manager Permission is required to delete foreign subscriptions
    Given a Data Steward with DATASET_PAYLOAD_READ but without DATASET_SUBSCRIPTION_MANAGE on P
    When the Data Steward deletes the subscription of client D
    Then the response is 404

  # AC-28 · #2547
  Scenario: A subscription only notifies about the own Dataset
    Given client C has a subscription on P for all ParkingSpot entities
    When an entity of Dataset W changes
    Then C gets no notification

  # AC-29 · #2547
  Scenario: Notification target outside the allowlist
    When client C creates a subscription on P with a target that the allowlist of P does not contain
    Then the response is 403

  # AC-30 · #2547
  Scenario: Notification target in a private network
    When the Data Owner adds "http://localhost:8080/" or "http://10.0.0.5/" to the allowlist of P
    Then the portal rejects the entry
    And when client C creates a subscription with the target "http://127.0.0.1/x"
    Or with a target whose host name resolves to a private or cluster-internal address, e.g. "https://kubernetes.default/" or "https://10.0.0.5.nip.io/"
    Then the response is 403

  # AC-31 · #2547
  Scenario: Anonymous subscription on open data
    Given Dataset P is open data
    When an anonymous client creates a subscription without an expiry time
    Then the subscription expires after at most one hour
    And the anonymous client cannot read, change or delete it

  # AC-32 · #2547
  Scenario: Anonymous subscription on a private Dataset
    Given Dataset P is not open data
    When an anonymous client creates a subscription on P
    Then the response is 401 or 403

  # AC-33 · #2548
  Scenario: Unrelease pauses the subscriptions
    Given Dataset P has active subscriptions
    When the Data Owner unreleases Dataset P
    Then the API of P is not reachable
    And no notification of P is sent
    And the subscriptions and the data stay

  # AC-34 · #2548
  Scenario: Release resumes valid subscriptions
    Given Dataset P was unreleased with paused subscriptions
    When the Data Owner releases Dataset P again
    Then subscriptions that are not expired and whose owner still has DATASET_PAYLOAD_READ are active again

  # AC-35 · #2548
  Scenario: Loss of the read Permission pauses the subscriptions of the owner
    Given client C has an active subscription on P
    When the Tenant Admin removes C from the Group that gives DATASET_PAYLOAD_READ on P
    Then the platform pauses the subscriptions of C on P
    And C gets them active again when C gets DATASET_PAYLOAD_READ on P again

  # AC-36 · #2548
  Scenario: End of open data deletes anonymous subscriptions
    Given Dataset P is open data with anonymous subscriptions
    When the Data Owner switches open data off for P
    Then the anonymous subscriptions of P are deleted

  # AC-37 · #2548 (changed 2026-10-15, see Decision log)
  Scenario: Remove an entity type from the NGSI-LD Data storage
    Given Dataset P was released with an NGSI-LD Data storage with the types ParkingSpot and EVChargingStation
    And the Data Owner unreleased P
    When the Data Architect replaces the type ParkingSpot of the Data storage with ParkingSite and confirms the data loss
    And the Data Owner releases P again
    Then the release deletes all entities and the history of type ParkingSpot in P
    And the entities of type EVChargingStation in P do not change
    And the entities of Dataset W do not change
    And a Dataset without an NGSI-LD Data storage is released without a call to the broker

  # AC-38 · #2548
  Scenario: Delete the Dataset
    When the Data Owner deletes Dataset P after unrelease
    Then all entities, the history and the subscriptions of P are deleted
    And the entities of Dataset W do not change

  # AC-45 · #2548 (added 2026-10-15, see Decision log)
  Scenario: NGSI-LD switched off with an existing NGSI-LD Dataset
    Given Dataset P with an NGSI-LD Data storage and API is released
    And the Operator switches NGSI-LD off
    When the Data Owner unreleases P and then deletes P
    Then both succeed and P is deleted from the portal
    And the NGSI-LD steps of the sagas are skipped with a warning
    And the entities, history and subscriptions of P stay in the broker database

  # AC-46 · #2543 (added 2026-10-15, see Decision log E10)
  Scenario: Two Pipelines write attributes into the same entity
    Given Dataset P has one NGSI-LD Data storage of type WeatherObserved
    And the Pipeline "Stammdaten" writes id, name and location from a SQL Data source into it
    And the Pipeline "Messwerte" writes id, dateObserved and temperature from an MQTT Data source into it
    When both Pipelines process a record with the local ID "station-12"
    Then the entity "urn:ngsi-ld:P:WeatherObserved:station-12" holds the attributes of both Pipelines
    And a record of one Pipeline does not remove an attribute that only the other Pipeline writes

  # AC-49 · #2543 (added 2026-10-19, changed twice 2026-10-19, see Decision log)
  Scenario: Several NGSI-LD Data storages of a Dataset with different entity types
    Given Dataset P has an NGSI-LD Data storage "ParkingSpot 1.0" and an NGSI-LD Data storage "EVChargingStation 1.0"
    And the Pipeline "Parkplätze" writes ParkingSpot and the Pipeline "Ladesäulen" writes EVChargingStation
    When a client reads the entities through the named API of P
    Then it gets the entities of both types
    And a third NGSI-LD Data storage "ParkingSpot 1.0" in P, from another Pipeline, is accepted and writes into the same entities
    And an NGSI-LD Data storage "ParkingSpot 1.1" in P is rejected while P has a Data storage "ParkingSpot 1.0"
    And a client write through the API of P with any other entity type is rejected with 400

  # AC-50 · #2545 (added 2026-10-19, see Decision log)
  Scenario: Data writes are off by default
    Given a Data Owner adds a named NGSI-LD API to Dataset P and does not change "Enable data writes"
    And P is released
    When a Data Consumer with DATASET_PAYLOAD_CREATE on P posts a valid entity to the API of P
    Then the response is 403
    And reads through the API of P still work

  # AC-51 · #2545 (added 2026-10-19, see Decision log)
  Scenario: Data writes switched on for one named API
    Given Dataset P has the named NGSI-LD APIs "read" and "write"
    And the Data Owner switches on "Enable data writes" for "write" only
    When the Data Owner releases P
    Then before the release the portal shows that "write" accepts writes after the release
    And after the release a Data Consumer with DATASET_PAYLOAD_CREATE can create an entity through "write"
    And a write through "read" is rejected with 403

  # AC-52 · #2550 (added 2026-10-19, see Decision log)
  Scenario Outline: Remove the last Data storage node and delete its data
    Given Dataset P has a <type> Data storage with data that only the Pipeline "A" writes into
    When the Data Architect removes the Data storage node from "A"
    Then the editor asks whether the data of the Data storage is deleted
    And when the Data Architect confirms and saves, the data and the Data storage are deleted
    And when the Data Architect declines and saves, the data stays and a new node can use the same Data storage again

    Examples:
      | type     |
      | FROST    |
      | PostGIS  |
      | NGSI-LD  |

  # AC-53 · #2550 (added 2026-10-19, see Decision log)
  Scenario: A shared Data storage asks only at the last node
    Given the Pipelines "A" and "B" write into the same NGSI-LD Data storage of P
    When the Data Architect removes the Data storage node from "A"
    Then the editor does not ask about the data
    And when the Data Architect then removes the node from "B", the editor asks

  # AC-54 · #2551 (added 2026-10-19, own MR)
  Scenario: Two Pipelines write into one PostGIS table
    Given Dataset P has a PostGIS Data storage with the table "messwerte"
    When the Data Architect connects the Pipelines "A" and "B" to that Data storage
    Then both Pipelines write rows into "messwerte"
    And a record of one Pipeline does not remove a column value that only the other Pipeline writes

  # AC-55 · #2547 (added 2026-10-19, see Decision log)
  Scenario: Subscriptions are off by default
    Given a Data Owner adds a named NGSI-LD API to Dataset P and does not change "Enable subscriptions"
    And P is released
    When a Data Consumer with DATASET_PAYLOAD_READ on P creates a subscription through the API of P
    Then the response is 403
    And an anonymous client of open data P gets 403 too

  # AC-56 · #2547 (added 2026-10-19, see Decision log)
  Scenario: Subscriptions switched off for an API that has subscriptions
    Given the named NGSI-LD API of P has "Enable subscriptions" on and active subscriptions
    When the Data Owner switches it off and releases P again
    Then the subscriptions of P send no more notifications
    And creating a subscription through the API of P is rejected with 403

  # AC-57 · #2548 (added 2026-10-19, see Decision log; assumption N4)
  Scenario: Unrelease reports success only when no write can change the data
    Given a client write to the API of P is running
    When the Data Owner unreleases P
    Then the route of P accepts no new request
    And the running write ends normally or with an error, without a rollback
    And the unrelease reports success only after the request timeout of the route has passed and the Pipelines of P are stopped

  # AC-58 · #2543 (added 2026-10-19, see Decision log; Q19)
  Scenario: The Pipeline sink accepts a ready NGSI-LD entity
    Given Dataset P has an NGSI-LD Data storage with the type ParkingSpot
    And the source of a Pipeline gives ready NGSI-LD entities
    When a record is an entity of type ParkingSpot with the @context of "ParkingSpot 1.0" or without @context
    Then the sink writes it with the Dataset P in the ID, after the validation against "ParkingSpot 1.0"
    But an entity of another type, with another @context or with invalid values goes to the failure relationship

  # AC-47 · #2549 (added 2026-10-16, see Decision log E11)
  Scenario: A Pipeline write has the time of observation
    Given the history is on
    And the Data structure "WeatherObserved 1.0" has the DateTime attribute dateObserved
    And the Mapping of the Pipeline maps the source field "zeitpunkt" to dateObserved
    When the Pipeline writes a record with dateObserved "2026-10-15T23:50:47Z" and temperature 12
    Then every attribute of the record in the entity has observedAt "2026-10-15T23:50:47Z"
    And the entity still has the attribute dateObserved with the value "2026-10-15T23:50:47Z"
    And GET /temporal/entities/<id>?timerel=after&timeAt=2026-10-15T23:00:00Z returns the value 12 with its time

  # AC-48 · #2549 (added 2026-10-16, see Decision log E11; changed 2026-10-19)
  Scenario: A Pipeline write without dateObserved gets no time of observation
    Given the history is on
    When the Pipeline writes a record without a value for dateObserved
    Or the Data structure has no attribute dateObserved
    Then the attributes of the record in the entity have no observedAt
    And the record is stored, not rejected
    And GET /temporal/entities/<id>?timeproperty=modifiedAt&timerel=after&timeAt=<before the write> returns the value
```

## 5. Edge cases

- **No data yet:** A query on a released Dataset with an empty Data storage
  returns an empty list, not an error.
- **Client sends an ID without the Dataset:** 400 with the required prefix in
  the message (AC-17). Clients with fixed IDs (v1 migration, Smart Data Models
  examples) write through a Pipeline, which adds the prefix.
- **Client sends its own `idPattern`:** accepted only when it starts with the
  prefix of the Dataset and cannot leave it (AC-11).
- **Linked entity retrieval (`join`, `joinLevel`):** a Relationship can point to
  an entity of another Dataset. The API does not embed that entity: with
  `join=inline` the Relationship keeps only the ID, with `join=flat` the entity
  is not in the list (AC-41). A `joinLevel` above the configured maximum is
  rejected (AC-42).
- **`/types` and `/attributes`:** show only the types and attributes of the
  Dataset, with counts of the Dataset only. A type without entities is not
  listed (AC-39, AC-40).
- **One Pipeline has exactly one Data storage node** (config adapter
  `FlowPath.derive`). A Dataset with several entity types needs at least one
  Data storage node for each type. Several nodes may have the same type; they
  use the same Data structure version (AC-49).
- **Entity type names are fixed:** the type name of an NGSI-LD model must be
  defined clearly before the first release. A later change of the name of the
  same type is not possible. The attributes can change: a new Data structure
  version applies after unrelease, change and release (Epic 301 #14); existing
  entities keep their attributes (Decision log 2026-10-19, Q16).
- **Several Pipelines write into one NGSI-LD Data storage** (AC-46): each write
  is an upsert that changes only the attributes of the record. Two Pipelines
  that write the same attribute: the last write wins. A Pipeline that is
  deleted or detached leaves its attributes in the entities; they go only with
  the Data storage or the Dataset.
- **Time of observation of Pipeline writes** (AC-47, AC-48): the sink takes
  `observedAt` from the attribute `dateObserved` of the record (convention of
  the Smart Data Models). A record without it gets no `observedAt`, also the
  master data of a second Pipeline (AC-46): the time of receipt is not shown as
  a time of observation (Epic 301 #7, 304 #3). A client write through the API
  sets `observedAt` itself (Q15). Values without `observedAt` are found with
  `timeproperty=modifiedAt`; with the default `observedAt`, `timerel` does not
  find them.
- **Late value** (`observedAt` older than the stored value): the newer write
  wins in the current value, as in every NGSI-LD broker; the history holds both
  values at the correct time. The same rule applies to Pipeline writes and API
  writes (Decision log 2026-10-19). Deviation from Epic 301 #7, #12 and 304 #4.
- **History recording fails:** the writer does not see the error. Deviation
  from Epic 304 #5.
- **Two writes to the same new ID at the same time from two Datasets:** not
  possible, the IDs differ by the Dataset.
- **Mapping before a Data storage:** the Mapping outputs only its target fields;
  source fields that it does not map are not passed on (H-12). Known gaps: a
  nested or array target keeps its whole top-level field; a Mapping without
  fields or one that replaces the root is not projected.
- **Broker not reachable:** the API returns 503; the Pipeline sink retries a
  limited number of times and then routes the records to failure and shows the
  error.
- **Client pauses a subscription itself:** a PATCH of `isActive` by the client
  removes the platform pause marker. RECONCILE then never changes the choice of
  the client.
- **Notification target behind wildcard DNS or a cluster name:** the plugin
  resolves the host name when the subscription is created or changed and
  rejects private and cluster-internal addresses (AC-30). A later change of the
  DNS answer (DNS rebinding) is stopped only by the egress NetworkPolicy of the
  broker, which is required (section 8).
- **Broker not reachable during a release:** a Dataset with an NGSI-LD Data
  storage is not released (like the other Data storages); a Dataset without one
  is not affected (AC-37).
- **RECONCILE runs during a release** (#2544, D17, K-2): the authz-repository
  can show the Dataset as not released for a short time after `PROVISION`
  wrote its folder (restart of the authz-repository, Kafka lag). `RECONCILE`
  keeps a folder that is younger than the grace period (default 5 minutes), so
  the released Dataset keeps its `@context`. After the grace period, the folder
  of a Dataset that is still not released is deleted.
- **Operator switches NGSI-LD off while NGSI-LD Datasets exist:** unrelease
  and delete still work; the NGSI-LD steps are skipped with a warning, and the
  NGSI-LD data stays in the broker database (AC-45). Staging and releasing such a
  Dataset stays blocked (AC-1).
- **Notification target not reachable** (behaviour of Scorpio, code read
  2026-10-19 on `development-quarkus`, `SubscriptionService`): HTTP(S): when
  the request fails without an answer (connection refused, timeout, DNS
  error), Scorpio sends it again at once, up to 3 more times (at most 4
  attempts, no wait between them). An answer with an HTTP error status is not
  retried. Redirects are not followed. MQTT: no retry by Scorpio; the QoS of
  the subscription applies (default 1). After the last failed attempt the
  notification is dropped; the next change sends the next notification.
  Scorpio records the failure in the status of the subscription; the owner and
  the manager see it. A receiver can get a notification twice when its answer
  is lost (D-h).
- **Data structure gets a new version while the Dataset is released:** the new
  version applies after unrelease, change and release (Epic 301 #14).
- **Upgrade:** a new feature, no existing NGSI-LD data. Installations with
  NGSI-LD off are not changed.
- **Large data volume:** assumption for tests: 10 000 entities, 10 attributes,
  one change per minute and entity for each Dataset.

## 6. Permissions and Tenant boundary

| Operation | Resource | Scope | Allowed for | Blocked for |
|---|---|---|---|---|
| read, query (incl. `POST /entityOperations/query`), temporal read (incl. `POST /temporal/entityOperations/query`) | Payload of the Dataset | Dataset | Group with `DATASET_PAYLOAD_READ`; anonymous when open data | everybody else |
| create (`POST /entities`, batch create) | Payload | Dataset | `DATASET_PAYLOAD_CREATE` | anonymous, read-only clients |
| update (PATCH, merge, batch update) | Payload | Dataset | `DATASET_PAYLOAD_UPDATE` | anonymous, read-only clients |
| upsert (`POST /entityOperations/upsert`) | Payload | Dataset | `DATASET_PAYLOAD_CREATE` **and** `DATASET_PAYLOAD_UPDATE` | clients with only one of them |
| replace of an entity (PUT `/entities/{id}`) | Payload | Dataset | `DATASET_PAYLOAD_UPDATE` | anonymous, read-only clients |
| replace of an attribute (PUT `/entities/{id}/attrs/{attr}`) | Payload | Dataset | `DATASET_PAYLOAD_UPDATE` | anonymous, read-only clients |
| delete entity or attribute, batch delete | Payload | Dataset | `DATASET_PAYLOAD_DELETE` | anonymous, read-only clients |
| create, read, change, delete own subscriptions | Subscription | Dataset | login + `DATASET_PAYLOAD_READ` (owner) | other clients (404) |
| create anonymous subscription | Subscription | Dataset | anonymous, only on open data, only create | private Datasets |
| list and delete all subscriptions of the Dataset | Subscription | Dataset | **new** `DATASET_SUBSCRIPTION_MANAGE` | everybody else |
| Context Source Registrations, entity maps, stored contexts | broker | – | nobody | everybody (403; anonymous 401) |
| read `@context` of an entity type of an available Data structure version (`GET …/jsonldContexts/{id}` on a named API of the Dataset; AC-3, AC-12) | Dataset | Dataset | Group with `DATASET_PAYLOAD_READ`; anonymous when open data | everybody else |

- **New Permission:** `DATASET_SUBSCRIPTION_MANAGE` (type DATA, Scope Dataset).
  The default Roles **Data Steward** and **Data Owner** get it; the other
  default Roles do not. A Tenant Admin can give it to other Roles.
- **Tenant boundary:** one installation has one Tenant. All Datasets share one
  NGSI-LD tenant of the broker. The boundary between Datasets is the Dataset in
  the ID. A client cannot select a broker tenant (AC-13).

## 7. Security and compliance

- TR-03187 requirements that apply: access control on every API request,
  input validation, protection of internal networks (SSRF) for notification
  targets, audit of write access, hardening of the broker image. Review by the
  security architect before the design is approved.
- Triggers from the Secure Development Guide, section 4: authorization (new
  Permission, new enforcement in the API gateway), new external interface
  (NGSI-LD API, outgoing notifications), separation of Datasets inside one
  broker tenant. Involve the security team.
- Personal data: the subscription ID contains the identity (`sub`) of the
  owner; only the owner and the manager see it. Entity data can contain
  personal data, as with STA and OWS.
- Secure defaults: NGSI-LD off; writes and subscriptions off for each API;
  allowlist of notification targets empty (no subscription possible until the
  Data Owner adds a target); private and cluster-internal targets always
  blocked; anonymous subscriptions at most one hour (Helm value). There is no
  limit on their number (Q18); the Operator limits the request rate (APISIX
  global rule). The history is on by default (D-e).
- Notification targets: one rule set in the portal (backend and frontend) and
  in the plugin. A `*` in an allowlist entry matches one or more whole host
  labels, never a part of a label. The plugin also resolves the host name of a
  target and rejects private, cluster-internal and reserved addresses. The
  egress NetworkPolicy of the broker is required as the second line (DNS
  rebinding).
- Logs: the owner part (`sub`) of subscription IDs is masked; broker response
  bodies are not written into logs or saga errors. Since D10 the OPA decision
  log records the NGSI-LD decisions; the OPA input holds no attribute values and
  no query values.

## 8. Operator impact

- New Helm values (secure default in brackets): NGSI-LD on/off (off), history
  on/off (on, D-e), database connection of the broker (none; required when
  NGSI-LD is on), maximum lifetime of anonymous subscriptions (1 hour),
  maximum `joinLevel` (1), Kafka topics with an installation prefix. There is
  no value for the number of anonymous subscriptions (Q18) and no shared dict
  for the plugin.
- One value, several consumers: the history switch goes to the broker and to
  the config adapter; the public API base URL goes to the config adapter
  (context base of the plugin, `previewUrl` of the context links). Since D2 the
  context IRIs do not use it. The Helm chart
  sets each from one value, so they cannot differ.
- The egress NetworkPolicy of the broker (no private, link-local and cluster
  ranges) is required, not optional.
- Switching NGSI-LD off does not delete NGSI-LD data. To remove it, delete the
  NGSI-LD Datasets before switching off, or drop the broker database after
  switching off. Datasets can still be unreleased and deleted when NGSI-LD is
  off (AC-45).
- The Operator provides **one** PostgreSQL database with PostGIS for the
  broker. The broker needs no right to create databases.
- Backup: the broker database follows the backup of the Operator.
- Upgrade note for all Data storages (H-12, release notes): a Mapping outputs
  only its target fields. PostGIS no longer writes an unmapped source field that
  has the name of a column; a Pipeline that filled an UPSERT key column only
  that way sends those records to the error sink after the upgrade.
- Migration and upgrade path: none; new component. Switching the history on
  later records from that time on, without back-fill.
- Resource footprint: Scorpio all-in-one, at least two replicas for high
  availability, topics in the existing Kafka. Values come from the PoC.
- Context backend (D11): new component with one replica and a PVC
  (ReadWriteOnce) of the Operator's storage class, and a Secret for the WebDAV
  write access. Its content is derived from portal-backend, so it needs no
  backup. After a lost PVC, unrelease and release the NGSI-LD Datasets; until
  then the named API answers 502 for the `@context` and broker writes fail
  (D14). While its pod restarts, writes to the broker can fail for a short
  time. `ngsild.context.reconcile.grace` (env `NGSILD_CONTEXT_RECONCILE_GRACE`,
  ISO-8601 duration, default `PT5M`): `RECONCILE` keeps folders younger than
  this; a larger value covers a longer lag of the authz-repository, and a folder
  of a Dataset that is not released stays longer (D17).

## 9. Open questions

- [x] Q1 Cut: one spec with eight local work items for now. Decide again
  before work items are filed in GitLab. — Developer
- [x] Q2 `/types` and `/attributes`: the guard plugin answers them itself
  (Decision log, AC-39, AC-40). — Developer
- [x] Q3 Linked entity retrieval: allowed; the guard plugin removes entities
  of other Datasets from the response (Decision log, AC-41, AC-42). — Developer
- [x] Q4 `DATASET_SUBSCRIPTION_MANAGE` is a Permission of its own; the default
  Roles Data Steward and Data Owner get it (Decision log). — Developer
- [x] Q5 Deviations from the Epics: decided 2026-10-19 (Decision log). D-a to
  D-e and D-g to D-i are closed; D-f is decided for now as Q17 (interim timer, events as a follow-up). Q16, Q18, Q19, F12, F15 closed 2026-10-19. — Product Owner
- [x] Q6 Context of the source (301 #3): closed world, only own `@context`
  documents (Decision log). The deviation from Epic 301 #3 is part of Q5. —
  Developer
- [x] Q7 Delivery attempts: Scorpio retries up to 3 times on a network error,
  not on an HTTP error status (code read). Deviation D-h from Epic 305 #10. —
  Developer
- [x] Q9 Architecture board and security architect: exception from ADR 044 for the guard plugin (11.0, draft ADR). Since D10 (2026-10-22) OPA decides every rule of the plugin, so ADR 023 and 032 are met. Open: may a gateway plugin for a third-party backend without own authorization parse the body and give the facts to OPA? Was: exception from ADR 023, 032 and 044. Blocks #2544. — Architecture board
  → Approved by the Architecture board on 2026-10-22, as written in 11.0, with the countermeasures there. See the Decision log.
- [x] Q10 Does Scorpio connect to Kafka with SASL/SCRAM (ADR 043)? Postponed 2026-10-21: the
  concept for authentication and ACLs of the platform Kafka is open and not implemented
  (civitas-core-deployment#333, https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-deployment/-/work_items/333). Scorpio uses the plain internal
  listener of the other components. SASL/SCRAM for Scorpio comes with #333, not with this
  feature (Decision log). — Developer
- [x] Q11 How does RECONCILE know which subscriptions the platform paused? A
  `receiverInfo` entry `X-Civitas-Paused-By-Platform: true` (Decision log). — Developer
- [ ] Q12 Minimum for `throttling` and `timeInterval` of subscriptions? Proposal:
  none in this feature; measure the load in the PoC. — Developer
- [ ] Q8 Does the validation schema of all payload forms fit into the route
  configuration of APISIX? — PoC
- [ ] Q13 Linked entity retrieval: the API of P never embeds an entity of
  another Dataset W, also when the client has `DATASET_PAYLOAD_READ` on W
  (AC-41). Is this correct, or must the API embed entities of Datasets that
  the client can read? Alternative: the API embeds entities of all Datasets
  that the client can read. Price: a Permission check for each embedded
  Dataset, and queries across Datasets, which the spec excludes. — Product Owner
- [x] Q15 Client writes through the API: must the guard plugin also set
  `observedAt` from `dateObserved` (or the time of the write), like the
  Pipeline sink (AC-47, AC-48)? — Closed 2026-10-19: no (D4). — Developer
- [x] Q16 Type names are fixed: only the name of a type. The attributes can
  change with a new Data structure version (section 5). — Product Owner
- [ ] Q17 D-f: all saga workflows must be event-driven, not driven by a timer
  (cron). Then RECONCILE every 5 minutes (Flowable timer) is not acceptable. Which
  events pause or delete a subscription when a Data Consumer loses the read
  Permission (Assignment, Group membership, role change) or open data ends? Today
  the platform has no events for Assignment and membership changes. Until this is
  decided, the timer stays as built. — Product Owner, Architecture board
  Interim decision 2026-10-19: the timer stays for now with a short interval
  (default 1 min, R-44). The event-driven design stays open as a follow-up
  for the Product Owner.
- [x] Q18 Anonymous subscriptions are limited in time only: at most 1 h by
  default (Helm value). No limit on the number for each Dataset (AC-44
  changed). — Product Owner
- [x] Q19 Epic 301 #2: yes, the Pipeline sink also accepts ready NGSI-LD
  entities from the source, under the closed world: the modelling must fit
  (modelled type, `@context` of the Data structure or none, valid values;
  AC-58). — Product Owner
- [x] Q20 AC-3: one Data structure version can be in several Datasets, so the
  `@context` URL of a version does not name a Dataset. — Closed 2026-10-19:
  `jsonldContexts` below the named API (D1), deny route for the internal
  endpoint (D7). — Developer (design)
- [x] Q23 Context URL of notifications (V-1, Run 5). Requirement (user,
  2026-10-20): the context URL is the same in both directions — the public
  URL `…/jsonldContexts/<URN>:<type>` that the client sends is also the URL in
  the notification and in `GET /subscriptions/{id}`. Scorpio 6.0.1 replaces it
  with its own implicit context URL (`scorpio.gateway.url`), and notifications
  do not go through APISIX, so the plugin cannot fix it. Options: **A** — a
  small patch in our Scorpio build (S1): when the subscription has a
  `jsonldContext`, Scorpio keeps it as the URL of the notification and does not
  load it; it compacts with the context of the request (internal URL, from
  the plugin). The plugin sets `jsonldContext` to the public URL when the client
  sends none. The receiver loads the URL with its own credentials (anonymous
  only on open data). **B** — notifications through an APISIX relay route that
  rewrites the URL (new route, the plugin must keep the target; more SSRF
  surface). **C** — known limit, documented. Recommendation: A. — User,
  Architecture board (patch of a third-party component)
  — Decided 2026-10-20 by the user: **A**. Built in the Scorpio image (S1):
  `scorpio/patches/0001-keep-jsonldContext-of-subscriptions.patch`; the plugin
  side in #2547. Rejected also: APISIX routes by the source of the caller
  (they do not change the notification, which does not pass APISIX). See the
  Decision log.
- [x] Q22 Delivery to civitas-core-deployment#397: from where and in which
  version does the deployment get the guard plugin (Lua, in
  civitas-core-platform) and the hardened Scorpio image? — Decided
  2026-10-20 by the Architecture board: **P1** — the platform pipeline
  publishes the plugin as a small image (`ngsi-ld-guard`, never run); an init
  container of the APISIX pod copies the Lua files into an emptyDir (pattern of
  `nifi-extensions`). **S1** — the platform pipeline builds the Scorpio image
  from the pinned source, hardens, scans and publishes it (`scorpio`). Both
  carry the version of the repository; the deployment changes them only at
  release. See the Decision log. — Architecture board, release owner
- [x] Q21 AC-49 and decision E10 still say "each entity type once in the
  Dataset", which D5 replaced (several Data storage nodes of one type, same
  version, D6). AC-12 still blocks all of `/jsonldContexts`, which D1 opens for
  `GET /jsonldContexts/{urn}`. → AC-49, AC-12, E10, section 3, 5 and 6
  corrected by `/refine-spec`, path B (2026-10-19). — Developer
- [x] Q14 Scorpio loads the `@context` documents directly from portal-backend.
  Must a separate backend serve them on the data path, or must Scorpio load
  them through APISIX like every other client? — Architecture board
  → A separate context backend on NGINX serves them, for clients through the
  named API and for Scorpio directly (D11). (2026-10-22)
- [x] Q24 The context backend is a new component (Q14, D11). Does the
  Architecture board record it in an ADR, or is the decision of 2026-10-22
  enough? — Architecture board
  → No ADR; the decision of Q14 is enough. (2026-10-22)

## 10. Decision log

| Date | Decision | Reason | Decided by (role) |
|---|---|---|---|
| 2026-10-14 | Scorpio completely, including the Temporal API and the subscriptions | No own history store, no own temporal adapter | Developer (concept owner) |
| 2026-10-14 | One NGSI-LD tenant for the Tenant: the Scorpio default tenant, one database | Operators provide databases partly by hand on external servers; one database for each Dataset cannot be managed. One installation has one Tenant | Developer |
| 2026-10-14 | The Dataset is part of every ID: `urn:ngsi-ld:<datasetId>:<type>:<id>`; subscriptions `urn:ngsi-ld:Subscription:<datasetId>:<sub>:<id>`. The Dataset UUID is used | IDs are unique in the broker tenant; with the Dataset in the ID, Datasets cannot read, change or detect the entities of others without a lookup. The UUID exists already | Developer |
| 2026-10-14 | No own fields (`coreDataset`, `coreOwner`) and no lookup before a write | Replaced by the Dataset in the ID | Developer |
| 2026-10-14 | Enforcement in an own APISIX plugin in Lua. OPA gets no request body and keeps the path-and-method mapping | No change of the OPA logic; no extra service | Developer |
| 2026-10-14 | The config adapter writes the data of the plugin into the route: Dataset ID, allowlist, maximum lifetime, entity types, validation schemas | No call to OPA or portal-backend for each request | Developer |
| 2026-10-14 | Client writes are validated against the Data structure; schemas come from Model Forge | Same data quality as through the Pipeline | Developer |
| 2026-10-14 | All payload forms that GS CIM 009 V1.9.1 allows for an operation | Standard conformance | Developer |
| 2026-10-14 | Subscriptions: owner in the ID, managers through the standard API; the plugin asks OPA a second time for the path `subscription-management`. **Replaced by D10 (2026-10-22)** | Complete standard API, no change of OPA | Developer |
| 2026-10-14 | Loss of Permission, unrelease, end of open data: the platform pauses or deletes subscriptions on events; no check before each notification | Without an OPA change, the owner has no token at delivery time | Developer, to the Product Owner (Q5) |
| 2026-10-14 | History with Scorpio, one global switch in the Helmfile; first only the Temporal API; unlimited retention | Lean variant; dashboard views later | Developer, to the Product Owner (Q5) |
| 2026-10-14 | Only the lean variant is built; parts of `feat/ngsi-ld` are reused | The full variant exists already | Developer |
| 2026-10-14 | `/types`, `/types/{type}`, `/attributes`, `/attributes/{attr}` are answered by the guard plugin: types and attributes from the route configuration, counts from count queries limited to the Dataset; types without entities are not listed | Scorpio does not filter these endpoints; blocking them breaks the standard and Epic 302 #8–10 | Developer |
| 2026-10-14 | Linked entity retrieval (`join`, `joinLevel`) is allowed; the guard plugin removes embedded entities of other Datasets (recognized by the Dataset in the ID): `inline` → Relationship keeps only the ID, `flat` → entity removed. Maximum `joinLevel` as Helm value, default 1 | Complete standard API; the check needs only the ID text | Developer |
| 2026-10-14 | Own Permission `DATASET_SUBSCRIPTION_MANAGE` (DATA, Scope Dataset) for the subscription manager; default Roles Data Steward and Data Owner. Rejected: manager = `DATASET_PAYLOAD_DELETE` | Coupling to a Payload Permission would make every technical client with delete rights a manager, with sight of all targets and owner IDs; this cannot be removed separately. Same Roles as in the full variant | Developer |
| 2026-10-14 | Closed world: writes accept only the `@context` of the Data structures of the Dataset and the NGSI-LD core context; no context of the source, no fallback URL. A foreign context becomes a Data structure first (later Model Forge import, out of scope) | Validation needs known terms; the platform loads no foreign URLs (no SSRF); the meaning of data does not depend on foreign servers | Developer, to the Product Owner (Q5) |
| 2026-10-14 | The spec keeps its position on all eight deviations from the Epics (D-a to D-h; D-h: Scorpio retries a notification up to 3 times on a network error) and gives them to the Product Owner | Reasons in the Product Owner discussion (decided 2026-10-19, see below) | Developer, to the Product Owner |
| 2026-10-14 | One spec with eight local work items for now; the cut is decided again before work items are filed in GitLab | The decisions (Dataset in the ID, guard plugin, route configuration) are shared by all work items | Developer |
| 2026-10-14 | The eight deviations D-a to D-h count as confirmed for the local work; the vote with the Product Owner is still open | Continue locally without waiting; a change by the Product Owner goes in through /refine-spec | Developer |
| 2026-10-14 | Design before the spec is approved: the developer designs locally; the spec stays `draft` | Local comparison of the variants | Developer |
| 2026-10-14 | ADR needed: exception from ADR 023, 032, 044 for the guard plugin (option a); OPA stays the decision point for Permissions; plugin denials logged in OPA decision log format. **Replaced by D10 (2026-10-22)** | The plugin decides the Dataset boundary and reads bodies; the ADRs exclude that at the gateway | Developer, to the architecture board |
| 2026-10-14 | Loss of read Permission, end of open data, expiry, unrelease: periodic RECONCILE (Flowable timer → adapter `ngsild`), owner rights from `authz-repository`; interval Helm value, default 5 min | No events exist for Assignment or membership changes; one mechanism covers all cases; fits ADR 031 | Developer |
| 2026-10-14 | Guard plugin installed with the custom plugin mechanism of the APISIX chart (ConfigMap), no own APISIX image. **Superseded 2026-10-20 (Q22):** the plugin comes from a plugin image, not from a ConfigMap | Smallest change to the deployment | Developer |
| 2026-10-14 | Validation schemas (JSON Schema 2020-12) generated by the config adapter from the inlined Data structure version and the NGSI-LD attribute types, shipped in the route configuration | Model Forge emits no events (ADR 052); the saga already carries the inlined Data structure | Developer |
| 2026-10-14 | Scorpio uses the platform Kafka with SASL/SCRAM and an installation prefix for topics. **SASL/SCRAM postponed 2026-10-21 (Q10)** | ADR 026, 043 | Developer |
| 2026-10-15 | Design approved by the developer. The developer coordinates the ADR (Q9) with the architecture board and the security architect asynchronously; the implementation assumes approval | Continue locally | Developer |
| 2026-10-15 | Implementation on branch `feat/ngsi-ld-lean` from `develop` in a separate git worktree (`civitas-core-v2/civitas-core-platform-lean`); civitas-core-deployment#397 (Helm) only in the dev environment of civitas-core-platform, the deployment repository is not changed | Keep `feat/ngsi-ld` and the local dev-environment changes of the developer untouched | Developer |
| 2026-10-15 | Platform pause marker = `notification.endpoint.receiverInfo` entry `X-Civitas-Paused-By-Platform: true`; the plugin hides it from clients and rejects it in requests | Scorpio 6.0.1 rejects unknown subscription members (400); receiverInfo is standard and kept; a paused subscription sends no notifications, so the header never leaves the platform | Developer |
| 2026-10-15 | Count queries of the plugin use `limit=1` | Scorpio 6.0.1 answers `NGSILD-Results-Count: 0` for `limit=0` | Developer |
| 2026-10-15 | Verify findings F-1 to F-15 (section 13) worked through with /refine-spec, path B (implementation showed gaps) | Gaps against the spec are fixed in code; the decisions below change the spec | Developer |
| 2026-10-15 | E1: PRUNE runs in the create saga (release), gated by `hasNgsiLdSink`, not in the update saga. AC-37 changed: a change of the entity type deletes the data of the old type at the next release. Removing a provisioned Data storage stays blocked (platform rule for all Data storages); deviation D-i from Epic 301 #15–18 to the Product Owner | Data storages change only through unrelease, change and release; the update saga made every Dataset update depend on the broker (F-2, F-3) | Developer, to the Product Owner |
| 2026-10-15 | E2: the plugin resolves the host name of a notification target and rejects private, cluster-internal and reserved addresses; the egress NetworkPolicy is a required part of civitas-core-deployment#397 | Name rules alone let cluster names and wildcard DNS through (F-1, SSRF) | Developer, to the security architect |
| 2026-10-15 | E3: with NGSI-LD off, stage and release of a Dataset with an NGSI-LD Data storage or API are rejected; the reconcile timer runs without error | A Dataset must not start a saga for a broker that does not exist (F-5) | Developer |
| 2026-10-15 | E4: a write without `@context` gets the context of its entity type from the plugin (AC-43) | Without it, Scorpio expands the terms with the default vocabulary, and queries and `/types` miss the entity (F-7) | Developer |
| 2026-10-15 | E5: one rule set for notification targets in portal and plugin; `*` matches whole labels only | Different rules confuse the Data Owner and let partial-label matches through (F-8) | Developer |
| 2026-10-15 | E6: the Pipeline validates values with the same value schemas as the plugin (AC-6) | Same data quality on both write paths (F-9) | Developer |
| 2026-10-15 | E7: a client PATCH of `isActive` removes the platform pause marker | RECONCILE must not override the choice of the client | Developer |
| 2026-10-15 | E8: AC-12 gives 401 for anonymous clients; PUT of one attribute needs only UPDATE; `POST /temporal/entityOperations/query` is allowed as READ; Helm sets the history switch and the API base URL from one value each | Standard behaviour and consistent configuration (F-6, F-15) | Developer |
| 2026-10-15 | E9: at most 100 anonymous subscriptions for each Dataset (Helm value); above that 403 (AC-44) | Anonymous subscriptions have no owner; limit their number (F-15) | Developer |
| 2026-10-15 | G-4 (path B): with NGSI-LD off, unrelease and delete of an NGSI-LD Dataset work; the NGSI-LD saga steps are skipped with a warning when the `ngsild` handler is not registered; the data stays in the broker database (AC-45, section 8). Rejected: blocking the switch-off while NGSI-LD Datasets exist (Helm value and portal data are separate; a start that fails on data is bad for operations); failing with a message (blocks the Data Owner) | The Data Owner must always be able to clean up; the broker database is the Operator's | Developer |
| 2026-10-15 | Second verification, open findings G-2, G-5 to G-11, G-13, G-14 implemented (contract section 11). G-2: the plugin fails closed (502) when it cannot check a response. G-13: with NGSI-LD off, a metadata update of a released NGSI-LD Dataset is rejected like stage and release (AC-1). Known limits instead of code: public suffixes in wildcard entries (G-10; the DNS check blocks internal targets), regex dialects PCRE vs. Java (G-5), rate limiting as an APISIX global rule of the Operator (G-8) | A boundary control must not fail open; consistent behaviour of the switch; the limits need a public suffix list, one regex engine or deployment configuration | Developer |
| 2026-10-15 | The portal stays stricter than the plugin for 9 allowlist entry forms (marked `portalValid: false` in the shared test vectors) | Safe default at the entry point; the plugin keeps the reference rules for runtime targets | Developer |
| 2026-10-15 | H-2 narrower than first planned: only the subscription create is limited to anonymous callers (`_open_data_anonymous_only`); the open-data POST queries stay open for logged-in callers without READ, like GET | Reads of open data are for everybody; only the subscription has an owner and limits | Developer |
| 2026-10-15 | H-1 embedded sub-attributes of a Relationship whose object has the own prefix pass the filter | They belong to the own Dataset; layer 1 blocks the known way to strip `id` | Developer |
| 2026-10-15 | ~~H-12: the NGSI-LD sink ignores unknown fields after a Mapping~~ → replaced: the Mapping itself outputs only its target fields; the sink keeps rejecting unknown fields (AC-6). Effect on all Data storages: PostGIS no longer writes an unmapped source field that has the name of a column; FROST reads only the mapped fields (unchanged) | Nothing but the target may come out of a Mapping | Developer |
| 2026-10-15 | H-13: the editor offers format `uri` for String attributes, so Relationships can be modelled (answers the editor part of PO question 11 technically; the PO can still decide otherwise) | Without it the typing rule `ref…` + `format: uri` cannot be used from the portal | Developer |
| 2026-10-15 | H-12 behaviour change for PostGIS accepted; it goes into the release notes. The two remaining gaps of the projection (nested/array targets, Mapping without fields or replacing the root) go to the discussion list (question 12), not into code now | Consistent rule "only the target comes out of a Mapping"; the gaps need the deep target structure | Developer |
| 2026-10-15 | E10: several Pipelines may write into one NGSI-LD Data storage (option A). The rule "a Data storage belongs to one Pipeline" does not apply to NGSI_LD; the other Data storages keep it. Rejected: B, several NGSI-LD Data storages with the same entity type in one Dataset (configuration twice, allowlist and `@context` link can differ); C, one Pipeline with several Data sources (rebuild of the flow planner for all Data storages). **Note 2026-10-19:** alternative B is allowed since D5, with one Data structure version for each type (D6); option A stays | Master data and measurements of one thing come from different Data sources (SQL, MQTT) and belong into one entity, e.g. a `WeatherObserved` with its `location` (required by the Smart Data Model) and its measurements. NGSI-LD merges the attributes of an entity anyway (upsert with `options=update`). Found while the demo collection `weather-ngsi-ld` was built | Developer, to the Product Owner (decided: AC-46 stays) |
| 2026-10-15 | AC-46 and E6: when an NGSI-LD Data storage is the target of several Pipelines, the config adapter does not set `Required Attributes` of `PutNgsiLdEntity` (each Pipeline writes only part of the attributes; upsert with `options=update` merges them). Value checks stay. With one Pipeline, required attributes are still checked | Otherwise every partial record would be rejected; same rule as the plugin for upsert with `options=update` | Developer |
| 2026-10-15 | Deleting a Data storage that a Pipeline still writes into returns 409 for all Data storage types (came with AC-46) | With n:m links a storage can be in use by several Pipelines; deleting it would break them | Developer; agreed by the Product Owner 2026-10-19 (F15) |
| 2026-10-15 | API change `DataSinkOutputDTO.pipelineId` → `pipelineIds` (list), came with AC-46; frontend adapted, `openapi.yaml` follows through the CI bot | A Data storage can have several Pipelines | Developer; agreed by the Product Owner 2026-10-19 (F16, release notes) |
| 2026-10-16 | E11 (path B, found in a manual test of the Temporal API): new work item #2549. The Pipeline sink sets `observedAt` on every attribute of the record from the attribute `dateObserved` (convention, no configuration); the time comes from the source through the Mapping. A record without `dateObserved` gets the time of the write. `dateObserved` stays an attribute. Rejected: a configurable time attribute for each Pipeline or Data storage; a reserved Mapping target `observedAt` (exception from H-12); rejecting records without the value (breaks partial records of AC-46); no `observedAt` and `timeproperty=modifiedAt` for clients | Without `observedAt`, the history values have no time of observation, and Temporal API queries with `timerel` (default `timeproperty=observedAt`) return nothing; AC-21 asks for the values with their time stamps. The source knows the time of the measurement, not the Pipeline | Developer |
| 2026-10-19 | `PUT /entities/{id}` (replace of an entity) needs only `DATASET_PAYLOAD_UPDATE`. Upsert keeps CREATE and UPDATE. Open work: OPA mapping and Rego test in #2545 (today CREATE and UPDATE) | Replace does not create an entity (GS CIM 009); Epic 300: "replacement operations require payload update permission" | Developer (Product Owner: no discussion needed) |
| 2026-10-19 | API writes and Pipeline writes behave the same: same checks against the Data structure, same known entity types and `@context`, same rule for late values. A deviation from an Epic that treats the two paths differently goes to the Product Owner as one point | Data in one Data storage must not depend on the write path | Developer |
| 2026-10-19 | AC-49 changed: a Dataset has one NGSI-LD Data storage for each entity type (as built); each type occurs once in the Dataset, enforced also in the database (R-30). All Data storages write into the data of the Dataset; one named API shows all types. No other type is accepted, on the Pipeline or the API. The allowlist of notification targets moves from the Data storages to the named API (R-49). Replaces "one NGSI-LD Data storage for each Dataset with several entity types" (R-38 dropped) | "One NGSI-LD storage per Dataset" of Epic 301 is met: all data of a Dataset are in one area of the broker. For the user, several Data storage nodes with the same or different models are the simple view; the rebuild gave no benefit. Remaining deviation from the Epics: only modelled types (D-b) | Product Owner |
| 2026-10-19 | AC-2 changed: the broker database comes from the platform deployment or from the Operator | Both are valid for operation | Product Owner |
| 2026-10-19 | AC-3 changed: the `@context` has the access rules of the Dataset; anonymous only for open data. Design open (Q20) | The model of a Dataset that is not open data must not be public | Product Owner |
| 2026-10-19 | AC-48 changed (N3): a Pipeline record without `dateObserved` gets no `observedAt` | Epic 301 #7, 304 #3: the time of receipt must not look like a time of observation. The time of receipt and the time of the write differ little, so nothing else changes; the current value stays "last write wins" | Developer (no Product Owner point) |
| 2026-10-19 | D-h: the spec follows the delivery behaviour of Scorpio (section 5). It is not a point for the Product Owner any more | Behaviour of the broker; a patch of Scorpio is not worth the cost | Developer |
| 2026-10-19 | N1 option 2: each named NGSI-LD API has the switch "Enable data writes", off by default, effective after release; the portal shows the change before the release (AC-50, AC-51). No switch "Require authentication for data writes": writes always need a login, also on open data (AC-16 stays) | Anonymous writes, even short ones, make the platform an open file store; without an identity there is no audit (TR-03187). Deviation from Epic 300 | Product Owner |
| 2026-10-19 | D-b option A: closed world on both write paths. Only modelled entity types and the `@context` of the Data structures and the core context. Type names must be defined clearly; a later change of the same type is not possible (Q16) | Same data quality on API and Pipeline; no foreign URLs loaded. Deviation from Epics 300, 301 #1, #3 | Product Owner |
| 2026-10-19 | D-c: the last write wins on both write paths (no comparison of `observedAt` before a write). #2549: `dateObserved` (Smart Data Models convention) is the source of the time of observation | Standard behaviour of every broker; API and Pipeline behave the same | Product Owner |
| 2026-10-19 | D-e: one global history switch, default **on** (Helm `ngsild.history.enabled: true`). D-d: "pipeline failures" means errors when the current value is written; errors of the history are not shown, because Scorpio builds the history itself from every write | The history is a main reason for NGSI-LD; Scorpio's history logic is internal to the broker | Product Owner |
| 2026-10-19 | D-i replaced by #2550: removing a Data storage node asks whether its data is deleted; yes deletes data (and history) on save, no keeps the data for a new node with the same model. Only the last node of a shared Data storage asks. For all Data storage types, own MR | Start again without deleting the Dataset (Epics 300, 301 #15–18, 303, 304), one rule for all Data storages | Product Owner |
| 2026-10-19 | #2551: several Pipelines may also write into one PostGIS table; own MR after this feature | Same need as AC-46 for NGSI-LD | Product Owner |
| 2026-10-19 | N4 (assumption): "cancels unfinished writes" means: after unrelease the route takes no new request; a running request ends normally or with an error, without a rollback; the unrelease saga reports success after the request timeout and when the Pipelines are stopped (AC-57) | Scorpio has no cancel for a running request; the result is the same for the client | Product Owner (as assumption) |
| 2026-10-19 | D-f open (Q17): saga workflows must be event-driven, not timer-driven. The 5-minute RECONCILE timer is in question | A cron-driven workflow gives a time window and load without a change | Product Owner |
| 2026-10-19 | D-g replaced: each named NGSI-LD API has the switch "Enable subscriptions", off by default, also for Datasets that are not open data (AC-55, AC-56). The limits for anonymous subscriptions stay as an assumption (Q18) | Subscriptions only where the Data Owner wants them | Product Owner |
| 2026-10-19 | F11: no own field type URI for now; the format `uri` on String attributes stays (H-13) | Small change is enough for now | Product Owner |
| 2026-10-19 | Q16: only the type name is fixed after the first release; the attributes can change with a new Data structure version | Type names are part of every entity ID and of the API; attributes develop | Product Owner |
| 2026-10-19 | Q19: the Pipeline sink also accepts ready NGSI-LD entities from the source (Epic 301 #2), under the closed world (AC-58) | Imports from v1 brokers without a Mapping; same data quality | Product Owner |
| 2026-10-19 | F15: 409 when a Data storage that a Pipeline still writes into is deleted, for all Data storage types. Replaces "final agreement open" of 2026-10-15 | Deleting it would break the Pipelines; #2550 is the way to remove it | Product Owner |
| 2026-10-19 | Q17 interim: RECONCILE stays as a timer with a short interval, default 1 min. Events instead of the timer stay a follow-up | Smaller time window now; the event design needs the Architecture board | Product Owner |
| 2026-10-19 | Q18: anonymous subscriptions are limited in time only (default 1 h); the limit of 100 for each Dataset (E9) is removed (AC-44 changed) | "Enable subscriptions" (off by default) already limits where subscriptions exist | Product Owner |
| 2026-10-19 | F12: the two gaps of the Mapping projection stay and are documented. F13 (PostGIS gets no unmapped source field) and F16 (`pipelineId` → `pipelineIds`) go into the release notes (R-36). Replaces "final agreement open" of 2026-10-15 | The deep projection needs the deep target structure; not worth it now | Product Owner |
| 2026-10-14 | Work locally first: no GitLab work items, no spec MR. The work items are local placeholders | Compare the variants before anything goes to GitLab | Developer |
| 2026-10-19 | D1 (Q20, AC-3): clients get the `@context` through the named API at the standard endpoint `GET …/ngsi-ld/v1/jsonldContexts/{urn}`; the guard plugin answers it for the URNs of the Dataset from the internal portal-backend endpoint; OPA maps it to READ. The public route `/v1/contexts/*` is removed. Rejected: a Dataset path in portal-backend with its own check (second authorization path next to OPA); a public context (PO decision AC-3). Known limit: a JSON-LD tool that loads the context without a token gets 401 on a Dataset that is not open data | The route already has the access rules of the Dataset; the path names the Dataset; standard endpoint | Developer (design) |
| 2026-10-19 | D2: the namespace of the term IRIs is the logical Data structure URN (without version and API domain) + `#`. Rejected: keep `<api base>/v1/contexts/<versioned URN>#` (a new version or domain changes every IRI, data become invisible, breaks Q16 and R-48); a namespace for each type name (two Data structures with one type name get one meaning) | IRIs must stay stable across versions and domains; location and meaning of a context are separate | Developer (design) |
| 2026-10-19 | D3 (#2549): the config adapter sets `Observed At Field` = `dateObserved` only when the Data structure version has `dateObserved` as String with format `date-time`; `dateObserved` stays an attribute; the sink converts the value to UTC for `observedAt` and sets it on every attribute of the record; an invalid value sends the record to failure. Rejected: any `date-time` attribute as the source (ambiguous); keep the offset (mixed time scales in the history) | AC-47, AC-48; one time scale for `timerel` | Developer (design) |
| 2026-10-19 | D4 (Q15, AC-58): a writer that sends NGSI-LD sets `observedAt` itself. API writes and ready entities from a source keep their `observedAt`; nothing is added or converted, only its format is checked. The `dateObserved` convention applies only to flat Pipeline records. Rejected: the plugin sets `observedAt` (changes standard writes, more plugin logic); the sink adds it to ready entities (path 2 and 3 would differ) | "API and Pipeline behave the same" for the two NGSI-LD paths; a flat record has no other way to give the time | Developer (design) |
| 2026-10-19 | D5 (replaces R-30 and the AC-49 rule "each type once"): a Dataset has one storage area in the broker (the Dataset in the entity ID). Several NGSI-LD Data storage nodes of a Dataset may have the same entity type, from one or several Pipelines. `validateUniqueNgsiLdEntityType` is removed; no database constraint | Matches the prototype and the PO decision of 2026-10-19 ("several Data storage nodes with the same or different models are the simple view"). AC-49 text and E10 must follow (Q21) | Developer |
| 2026-10-19 | D6: all NGSI-LD Data storages of one Dataset with the same entity type use the same Data structure version; otherwise the portal rejects the save (409). Rejected: different versions, the plugin accepts the attributes of all of them (API writes not checked against one version) | The plugin, the `@context` and the validation need one rule set for each type | Developer |
| 2026-10-19 | D7: the internal endpoint `/v1/contexts/{urn}` stays without authentication for Scorpio, NiFi and the plugin; APISIX gets a deny route `/v1/contexts/*` (404) above the portal-backend route; NetworkPolicy of portal-backend. Rejected: a second port of portal-backend (more Helm and Spring change); context documents in the route configuration (Scorpio still needs a URL) | The portal-backend route `/v1/*` would otherwise let every logged-in user read every model (found in the design) | Developer (design) |
| 2026-10-20 | D8 (V-2): each entity type has its own `@context`, ID `<Data structure version URN>:<entity type>` (one path segment; the URN ends with a version, a type has no colon). Paths: `…/jsonldContexts/{id}` (C8) and `/v1/contexts/{id}` (C10). The context holds an explicit term for the entity type and for each attribute; no own `@vocab`. Rejected: core context first (forbidden: it must come last and is `@protected`); the types of all sinks in the context of the version (the document would change and Scorpio and clients cache it); `entityType` equal to the model title (free input since #2543) | The core context v1.9 sets `@vocab` to the NGSI-LD default namespace and comes last, so an own `@vocab` has no effect. A type that was no term expanded to `https://uri.etsi.org/ngsi-ld/default-context/<type>`, which contradicted C9 | Developer, after verification Run 5 |
| 2026-10-19 | Q21 (`/refine-spec`, path B): AC-49 accepts several NGSI-LD Data storages with the same entity type and rejects another Data structure version of a type that the Dataset already has; AC-12 allows `GET /jsonldContexts/{urn}` for the URNs of the Dataset and gives 404 for other URNs; E10 gets a note. Sections 3, 5 and 6 follow. The AC-49 decision of 2026-10-19 above stays as history | The texts must agree with D1, D5 and D6. Acceptance criteria changed: the Product Owner sees them again in the spec MR | Developer, to the Product Owner |
| 2026-10-19 | `/refine-spec` (path B) for civitas-core-deployment#397: the deployment notes in section 12 follow D-e (history on), Q17 (reconcile 1 min), Q18 (no shared dict) and design 11.10 (deny route for `/v1/contexts/*`, NetworkPolicy of portal-backend, no public context base value). Delivery of the plugin and the Scorpio image is open (Q22). AC-1 and AC-2 do not change | The notes were older than the decisions of 2026-10-19; the delivery path across repositories was not described | Developer |
| 2026-10-20 | Q22: **P1** — the guard plugin is a small image of civitas-core-platform (`ngsi-ld-guard`, Lua files below `/opt/civitas/apisix-plugins`, never run). An init container of the APISIX pod copies them into an emptyDir; APISIX mounts it read-only and loads it through `extra_lua_path`. **S1** — the Scorpio image is built in the civitas-core-platform pipeline from the pinned source (6.0.1), distroless, non-root, `linux/amd64` and `linux/arm64`, scanned and published (`scorpio`). Both carry the version of the repository; the deployment changes them only at release. Rejected: own APISIX image (APISIX updates tied to the platform build), a copy of the Lua files in the deployment repository (two copies of security code), a Helm chart with the ConfigMap, download at pod start, Kubernetes image volumes (Kubernetes version of the Operator); for Scorpio: a separate repository, the upstream image (not hardened, amd64 only), the upstream binaries on our base image | One source of the plugin code, versioned and scanned like the other platform images; same pattern as `nifi-extensions`; container image guidelines | Architecture board |
| 2026-10-20 | Q23 option A: the `jsonldContext` of a subscription is the context URL in both directions. The platform patches Scorpio 6.0.1 in its image build (`scorpio/patches/0001-keep-jsonldContext-of-subscriptions.patch`): Scorpio keeps the `jsonldContext` of the client as the URL of the notifications (`Link`, `@context`) and of `GET /subscriptions/{id}`; it never loads it (create, notification), and it compacts with the context of the request. The patch also sets the `Link` header after a PATCH and sends the tenant header only for a named tenant. Contract with the plugin: on create and PATCH, body `jsonldContext` = public URL, no body `@context`, `Link` = internal URL of the same document, `Content-Type: application/json`. Rejected: B (relay route, more SSRF surface), C (known limit), APISIX routes by the source of the caller (the notification does not pass APISIX; the source address is a weak identity in the cluster) | Requirement of the user: the same URL in both directions; the public URL needs credentials, so the broker must not load it; S1 gives the platform its own Scorpio build | User |
| 2026-10-20 | D9 (W-4): names that the NGSI-LD core context v1.9 defines keep their core IRI. The context document gives them no own term (the core context comes last, is `@protected` and wins). Member names of an NGSI-LD entity or attribute (`value`, `object`, `objectList`, `objectType`, `languageMap`, `vocab`, `json`, `valueList`, `observedAt`, `createdAt`, `modifiedAt`, `deletedAt`, `datasetId`, `instanceId`, `unitCode`, `scope`, `lang`, `previous…`) are rejected as attribute names (release of the NGSI-LD Data storage). An entity type must not be a core term (portal-backend 400, config adapter). Other core terms (`description`, `status`, `location`, …) stay allowed as attributes, with the core IRI (`name` is no core term and gets an own term; X-5). Added 2026-10-21 (X-6): the six terms of the core context v1.9 that the core context of Scorpio 6.0.1 does not define (`EntityMap`, `entityMapLifetime`, `jsonldContext`, `lastN`, `ngsildConformance`, `splitEntities`) are also rejected as attribute names: a client with the official core context and the broker would expand them to different IRIs, whatever our context says. Check the list again when Scorpio is updated. Rejected: reject all core terms as attributes (`status`, `name`, `location` are common in Smart Data Models); core context first (forbidden) | The core context wins for its terms; C9 must say what really happens. Member names make the entity ambiguous. Core names for standard attributes give interoperability | Developer, after verification Run 6 (user: "fix") |
| 2026-10-21 | Q10 postponed: Scorpio uses the plain internal Kafka listener, like the other components. SASL/SCRAM and ACLs for Scorpio come with civitas-core-deployment#333. Deviation from ADR 043 stays open until then | The concept for authentication and ACLs of the platform Kafka is open and not implemented; #397 does not wait for it | Developer |
| 2026-10-22 | D10 (option D): the guard plugin is a PEP only. It parses and normalizes the request, sends the facts to OPA and enforces the decision; OPA decides every rule of 11.4 in the new Rego package `civitas/ngsild`. Cut: OPA decides the Dataset boundary of every ID (path, query, body, batch, subscription, response), the `idPattern` prefix, known types and attributes, own contexts, `joinLevel`, owner or manager, allowlist and resolved addresses of a target, `expiresAt`, the switches. The plugin keeps parsing, normalization, input validation (path characters, size, compact keys, values against C4), the `idPattern` syntax check and rewrite, all rewrites, DNS resolution, executing the decision, `/types` and `/attributes`, fail closed. Input: the plugin sends the route configuration C3 with the facts (C11). Calls: the `opa` plugin stays unchanged for the Permission; the guard calls `civitas/ngsild/decision` once per request (manager Permission included, the pseudo endpoint `subscription-management` goes) and once per filtered response page. The input holds no attribute values and no query values; `mask.rego` masks the owner part of subscription IDs; the plugin logs only technical errors (R-21 obsolete). OPA not reachable → 503. Rejected: the plugin decides the rules (design until 2026-10-21; deviation from ADR 023, 032, 044); OPA fetches C3 with `http.send` (new endpoint and cache, no security gain); the guard replaces the `opa` plugin (Permission path differs from STA and OWS); values against C4 in Rego (must equal the Pipeline rules in Java and NiFi) | Fits the platform design: APISIX is the PEP and OPA the PDP (ADR 023); rules as policy as code with Rego tests; decisions in the OPA decision log (ADR 032). Only the exception from ADR 044 stays (Q9) | Developer (design) |
| 2026-10-22 | `/refine-spec` (path B) for D10: no acceptance criterion changes; the behaviour for clients stays. Design 11.0 to 11.10 follows. The rebuild comes before the merge of #2544, in MR !976, no interim approval. #2544, #2546 and #2547 go back to `designed`, #2542 to `implemented` (its context rule is rebuilt with #2544); #2545 stays `designed`. #397, #2543, #2548 and #2549 do not change | Where a rule is decided changes, not what it decides | Developer |
| 2026-10-22 | Q9 decided: exception from ADR 044 for the guard plugin approved. The plugin parses the body of requests to Scorpio and gives the facts to OPA (D10). Conditions: an allowed and a blocked Rego test for every rule, Lua parser tests with the attack list (11.8), a CI job for both, the NetworkPolicy for Scorpio, review by the security architect | Scorpio has no own authorization; OPA decides every rule (ADR 023, 032 met); the residual risk is a parser difference, which the conditions limit | Architecture board |
| 2026-10-22 | Q14 decided: a separate context backend on NGINX serves the `@context` documents. Clients load them as before through the named API (`GET …/jsonldContexts/{urn}`, OIDC, OPA READ; AC-3, AC-12 unchanged); only the upstream of that route changes to the context backend. Scorpio loads them directly from it | The `@context` documents leave the portal-backend on the data path; no endpoint without authentication in portal-backend | Architecture board |
| 2026-10-22 | D11 (`/refine-spec`, path A, for Q14): (1) one folder for each released Dataset, `/<datasetId>/<URN>:<type>`, one document for each entity type of its NGSI-LD Data storages. (2) All internal readers use this internal URL: Scorpio, the NiFi sink and the guard plugin (C3). The portal-backend endpoint `/v1/contexts/{id}` (C10, D7, D8) goes; the APISIX deny route `/v1/contexts/*` stays as defence in depth. (3) config-adapter-ngsild writes and deletes the documents with WebDAV. NGINX has two listeners: read (GET, HEAD only) for APISIX, Scorpio and NiFi; write (PUT, DELETE, MKCOL) with Basic Auth from a Secret. A NetworkPolicy allows only config-adapter-ngsild on the write listener. (4) The release saga writes the folder before the route and the Pipelines start; a failed write fails the release (compensation). Unrelease and delete remove the folder after the Pipelines and the route stopped. (5) One replica with a PVC (ReadWriteOnce); RECONCILE (Q17) compares the folders with the released Datasets, writes missing or different documents again and deletes others. The work goes into #2544 (task list); #2542 stays `implemented`. Rejected: a separate public route to the backend (second set of access rules next to D1); only Scorpio on the backend (two sources of one document); a new config adapter (more Helm and operation); one listener without authentication (network origin is a weak identity, Q23); several replicas with ReadWriteMany (not every Operator has it) or with emptyDir (the adapter must write to every pod) | One source of the documents; write access only for one component with its own credentials; the lifecycle follows the release of the Dataset, so a Dataset that is not released has no `@context` | Developer, for the Architecture board |
| 2026-10-22 | D12: portal-backend puts the finished `@context` document of each NGSI-LD sink into the release payload (C13); config-adapter-ngsild only writes it. Rejected: the adapter builds the document from the inlined model (second builder that must stay equal, as R-39) | One builder | Developer |
| 2026-10-22 | D13: in `dataset-create.bpmn` the NGSI-LD steps `PROVISION` and `PRUNE` move before `CREATE_ROUTE`, so the documents exist before the route and the Pipelines start (D11 point 4). A failed write fails the release; the compensation deletes the folder. Rejected: keep the order and accept a short time with 404 and failing writes | D11 requires the documents before the route | Developer |
| 2026-10-22 | D14: D11 point 5 narrowed. `RECONCILE` lists the folders on the write listener and deletes each folder whose Dataset is not released or unknown in authz; it cannot write missing documents, because it has no source for them. The PVC keeps the documents over restarts. The plugin answers 502 and logs an error when the backend has no document for an ID in C3. Repair: unrelease and release (operator note). Rejected: the adapter keeps a copy in its database (new table and migration) | Documents of an AVAILABLE version never change; a loss needs a lost PVC | Developer |
| 2026-10-22 | D15: the context backend uses the upstream NGINX image without root (`nginx-unprivileged`), pinned by digest, with the standard WebDAV module and a configuration from a ConfigMap; no platform image. Rejected: an image built in the platform pipeline (Q22 pattern; needed for Scorpio because the upstream image was not hardened and amd64 only, not needed here) | Upstream image is maintained, multi-arch and runs without root; no own code in the image | Developer |
| 2026-10-22 | D16: `serve_context` of the plugin stays the path for clients (OPA decides, then the plugin reads from the read listener); no separate APISIX route to the backend. The internal URL contains the Dataset folder (C3, NiFi, `ScorpioClient`) | Same access rules and code path as D1; only the source changes (Q14 answer "only the upstream changes") | Developer |
| 2026-10-22 | Design 11.11 (context backend, D11 to D16) approved | — | Developer |
| 2026-10-22 | D17 (`/refine-spec`, path B, K-2 of Run 9): D14 narrowed. `RECONCILE` keeps the folder of a Dataset that is not released when the folder is younger than a grace period: `ngsild.context.reconcile.grace`, default `PT5M` (five intervals of Q17). The age is the modification time of the folder in the listing of the write listener; `PROVISION` writes the folder again, so its time is new after each release. Without a modification time the folder is kept. #2544 goes back to `implemented`. Rejected: delete only after two runs in a row (state in the adapter, window of one interval only); check a running saga (the ngsild adapter needs Flowable, more coupling); accept with an operator note (a released Dataset without `@context` until unrelease and release) | The authz-repository can be behind the saga for a short time; a deleted folder of a released Dataset is not repaired by `RECONCILE` (D14) | Developer |

---
<!-- The sections below are written by later phases. Leave the headings. -->

## 11. Design

> **#2549, the `@context` access (Q20, R-50) and Data storage nodes of one type:** designed
> 2026-10-19 in 11.10. Where 11.10 and 11.1 to 11.9 disagree, 11.10 applies.

> **Context backend (Q14, D11, 2026-10-22):** designed in 11.11. Where 11 names the portal-backend
> endpoint `/v1/contexts/{id}` (C10, D7, D8) as the source of the `@context`, 11.11 applies.

Input: the concept interview of 2026-10-14, code of
`feat/ngsi-ld` and `develop` (2026-10-14), valid ADRs. Precondition: the
spec is still `draft`; the developer decided to design locally before the
Product Owner approves it (Decision log). The design depends on an
architecture decision: see 11.0.

### 11.0 Architecture decision needed first

Changed 2026-10-22 (D10, option D). The guard plugin is a Policy Enforcement
Point (PEP) only: it parses and normalizes each request, sends the facts to
OPA and enforces the decision. OPA decides every rule in Rego. This follows
ADR 023 (APISIX is the PEP, OPA the PDP) and ADR 032 (authorization logic in
OPA, OPA decision log). Until 2026-10-21 the plugin decided the rules itself,
which was in conflict with ADR 023, 032 and 044.

One conflict stays:

- ADR 044 rejects body parsing and custom plugin work at the gateway for
  authorization rules. Its reason does not apply here: there, the rule needs
  saved state that only the backend has, and an own backend can check it.
  Scorpio is a third-party backend without authorization, the gateway is the
  only enforcement point, and the decision needs only the request.

The exception goes into an ADR (or the missing document of ADR 046,
documentation#161). Proposed content (ADR draft, not filed):

- Scorpio runs with its default tenant and one database from the Operator.
  One tenant (database) per Dataset is not manageable for Operators that
  provide databases by hand.
- The APISIX plugin `ngsi-ld-guard` (Lua) runs on every NGSI-LD route after
  `openid-connect` and `opa`. The `opa` plugin decides the Permission (path
  and method), as on every route. The guard plugin then:
  - parses, decodes and normalizes the request, and rejects malformed input
    (path characters, size limits, keys that are not compact, values that are
    not valid against the validation schemas C4);
  - sends the facts of the request and the route configuration C3 to the OPA
    policy `civitas/ngsild/decision` (C11): once per request, and once per
    filtered response page with the entity IDs of the response;
  - enforces the decision: it rejects the request, removes denied entries of a
    batch or of a response, and does the rewrites (`idPattern`, `@context`,
    `Link`, subscription ID).
- OPA decides the Dataset boundary of every ID, the entity types and
  attributes, the own contexts, `joinLevel`, the subscription rules (owner or
  manager, allowlist, resolved addresses, lifetime), the switches, and which
  entities of a response the client gets (11.4).
- The OPA input holds facts only, never attribute values or query values. The
  OPA decision log records every decision (ADR 032); `mask.rego` masks the
  owner part of subscription IDs. The plugin logs only technical errors, as
  JSON (ADR 034).
- Fail closed: OPA not reachable → 503; a response that cannot be checked →
  502.
- The plugin configuration comes only from the config adapter (saga) through
  the route. The exception applies only to NGSI-LD routes.
- Rejected alternatives: one tenant per Dataset (see above); an own backend
  service before Scorpio (variant "full": more state, attack surface and
  code); the plugin decides the rules itself (design until 2026-10-21); the
  raw body to OPA (APISIX 3.18 does not send the body to OPA, ADR 044 rejects
  body forwarding, and Rego would have to parse JSON-LD); a scope or field
  instead of the ID prefix (Scorpio does not filter by them on operations by
  ID).
- Consequences: custom Lua code in the gateway parses security-relevant
  input. A parser that reads a request differently from Scorpio lets OPA
  decide on wrong facts. Isolation is logical, not physical. Required: an
  allowed and a blocked Rego test for every rule; parser tests in Lua with the
  attack list (11.8); a CI job for both; NetworkPolicy so that only APISIX,
  NiFi and the config adapter reach Scorpio; review by the security
  architect.

The architecture board approved this exception on 2026-10-22 (Q9), with the
countermeasures above as conditions.

### 11.1 Affected components

| Area | Component | Change |
|---|---|---|
| helm | new component `scorpio` (civitas-core-deployment) | New Helm chart and hardened image: Scorpio all-in-one with Kafka, at least 2 replicas, default tenant only, external database from the Operator, Kafka with SASL/SCRAM (postponed, Q10) and installation prefix for topics, history switch, NetworkPolicy (ingress only from APISIX, NiFi, config adapter; egress to the database, Kafka and the internet for notifications, no private or cluster ranges) |
| helm | `apisix` | Install the guard plugin from the plugin image of the platform (init container, emptyDir, Lua path; Q22), add it to the plugin list |
| helm | `config-adapters` | New values: broker URL, history switch, reconcile interval, maximum lifetime of anonymous subscriptions, maximum `joinLevel` |
| apisix | **new** plugin `ngsi-ld-guard` (Lua, new folder in civitas-core-platform) | PEP (D10): parses and normalizes every request of an NGSI-LD route, asks OPA (`civitas/ngsild/decision`, C11) and enforces the decision (11.4); answers `/types` and `/attributes`; filters responses; logs only technical errors (ADR 034) |
| config-adapter | `config-adapter-apisix` | Upstream of an NGSI-LD route is Scorpio, not the gateway. Adds the guard plugin with its configuration (11.2 C3) to the route body; keeps it on update and restore. Removes any client header `NGSILD-Tenant`. Reuse from `feat/ngsi-ld`: `RouteUpstreamKind`, `RouteUpstreams`, `PathRewrite`, route label |
| config-adapter | `config-adapter-ngsild` | New lean handler: PROVISION, PAUSE, UNPROVISION, RECONCILE (11.2 C5). No tenant database, no history tables, no gateway configuration. Reuse: `ScorpioClient`, `NgsiLdSinks`, saga skeleton |
| config-adapter | `config-adapter-api` | Entity ID rule with the Dataset (11.2 C1); generator of validation schemas from a Data structure version (11.2 C4). Reuse: `NgsiLdSchema`, `ApiStandard.NGSI_LD` |
| config-adapter | `config-adapter-nifi` | NGSI-LD sink stage passes the Dataset ID to the processor instead of a tenant |
| config-adapter | `config-adapter-flowable` | Steps in create, update, unrelease and delete workflows (from `feat/ngsi-ld`); **new** timer workflow for RECONCILE |
| nifi-extensions | `nifi-ngsild-processors` | `PutNgsiLdEntity`: new property Dataset ID, ID rule with the Dataset, no tenant header. History processor not taken |
| portal-model | enums | `DataSinkType.NGSI_LD`, `ApiStandard.NGSI_LD`, `PermissionName.DATASET_SUBSCRIPTION_MANAGE`, `RoleDefault` (Data Steward, Data Owner). Not taken: `NGSI_LD_HISTORY`, `NGSI_TEMPORAL_SUBSCRIPTION` |
| portal-backend | sinks, named APIs, contexts | NGSI-LD sink configuration with allowlist; named API standard; public `@context` endpoint; context links. Reuse from `feat/ngsi-ld` without history parts |
| model-forge | runtime schemas | NGSI-LD sink in `datasink.schema.json`; no connector |
| authz | OPA data, provider, **new** package `civitas/ngsild` | NGSI-LD path mapping from `feat/ngsi-ld`, including `temporal` (READ). The package `civitas/ngsild` decides the rules of 11.4 (D10, C11) and evaluates the manager Permission; the pseudo endpoint `subscription-management` is removed. `mask.rego` masks the owner part of subscription IDs |
| portal-frontend | Data storage panel, API page | NGSI-LD panel and API configuration page from `feat/ngsi-ld`; allowlist field; no history panel |
| authz-repository | user context | No change; RECONCILE reads it |
| dev-environment | ngsi-ld, apisix | Scorpio without gateway and history databases; APISIX mounts the plugin |

### 11.2 Contracts

All contracts are new. Our components are released together, so no backward
compatibility between them is needed. The public NGSI-LD API follows
GS CIM 009 V1.9.1 with the deviations D-a to D-h.

| # | Contract | Content | Consumers |
|---|---|---|---|
| C1 | Entity ID | `urn:ngsi-ld:<datasetUuid>:<entityType>:<localId>`. The Pipeline builds it from the local ID; a client must send it complete | Clients, NiFi, plugin, adapter |
| C2 | Subscription ID | `urn:ngsi-ld:Subscription:<datasetUuid>:<owner>:<localId>`; `<owner>` = `sub` of the token, or `anonymous`. The plugin sets it; a client ID with another Dataset or owner is rejected | Clients, plugin, adapter |
| C3 | Guard plugin configuration (on each NGSI-LD route) | Dataset ID; for each entity type: allowed attributes with NGSI-LD type, `@context` URL, validation schemas; allowlist of notification targets; maximum lifetime of anonymous subscriptions; maximum `joinLevel`; history on or off; internal broker URL; OPA URL and the policy path `civitas/ngsild/decision` (D10). The plugin sends it in the OPA input (C11) | config adapter (writes), plugin (reads), OPA (in the input) |
| C4 | Validation schemas | JSON Schema 2020-12 (ADR 045, 048), one per entity type and payload form (normalized, concise, keyValues for writes where the standard allows it; partial forms for PATCH). Generated by the config adapter from the inlined Data structure version and the NGSI-LD attribute types | plugin, NiFi processor |
| C5 | Saga commands, adapter `ngsild` (when the handler is not registered, the orchestrator skips the NGSI-LD steps of unrelease and delete with a warning, AC-45; added 2026-10-15) | PROVISION (check broker reachable, nothing to create); PRUNE (create saga after PROVISION, only with an NGSI-LD Data storage: delete entities and history of types that are no longer in the Data storages — changed 2026-10-15, was in the update saga); PAUSE (deactivate all subscriptions of the Dataset); UNPROVISION (delete entities, history and subscriptions of the Dataset, in pages, idempotent); RECONCILE (11.3 flow 4) | Flowable orchestrator |
| C6 | NiFi processor `PutNgsiLdEntity` | Property Dataset ID (required) replaces the tenant property; failure relationship with the cause for invalid entities | config adapter NiFi stage |
| C7 | Helm values | `ngsild.enabled` (false), `ngsild.history.enabled` (true), `ngsild.database.*` (required when enabled), `ngsild.subscriptions.anonymousMaxLifetime` (1h), `ngsild.subscriptions.reconcileInterval` (1m, interim until Q17), `ngsild.query.maxJoinLevel` (1), Kafka SCRAM user and topic prefix | Operator |
| C8 | Public API path | `https://api.<domain>/v1/datasets/{datasetId}/{slug}/ngsi-ld/v1/…` (ADR 039, 040) | Clients |
| C11 | OPA input and result of `civitas/ngsild/decision` (D10, added 2026-10-22) | Input: `request` (method, normalized path without query values, operation, entity and subscription IDs, types, attribute names, context URLs, `joinLevel`, host and resolved addresses of a notification target, `expiresAt`, the token as for the `opa` plugin) and `ngsild` (C3 without the broker URL). For a response page: the entity IDs of the response. Result: `allow`, `reason`; for a batch the denied entries with reason; for a response the allowed entity IDs. Never attribute values or query values | plugin (sends), authz (decides) |

### 11.3 Data and migration

- **Broker data:** entities, history and subscriptions of all Datasets in the
  one database of the Operator (Scorpio schema). The platform creates no
  database and no table there.
- **Platform data:** NGSI-LD sink configuration (Data structure, entity type,
  allowlist) in the existing sink storage of portal-backend; no new table. An
  NGSI-LD Data storage can be the target of several Pipelines (E10); the
  relation from Data storage to Pipeline must allow that for NGSI_LD.
  The guard plugin configuration lives in the APISIX route (etcd) and is
  rebuilt from the saga on every update.
- **Upgrade:** new feature. Installations with `ngsild.enabled=false` do not
  change. No migration of existing data. Switching the history on later
  records from that time on.
- **Backup:** the Operator backs up the broker database. APISIX routes can be
  rebuilt from the platform.

### 11.4 Rules of the guard plugin

| Request | Rule |
|---|---|
| Every request | Remove `NGSILD-Tenant`. Work only on the normalized path. Reject bodies above a size limit. Reject keys that are not compact (`ngsi-ld:…`, full IRIs) and any `@context` other than the contexts of the Dataset and the core context |
| ID in the path (Core, Temporal, subscriptions) | ID must start with the prefix of the Dataset (C1, C2), else 404 |
| Query without `id`/`idPattern` | Add `idPattern=^urn:ngsi-ld:<ds>:` |
| Query with `id` | Every ID with the prefix, else 400 |
| Query with `idPattern` | Must start with the literal prefix; the rest is accepted only without top-level alternation and with balanced groups; then wrapped as `^urn:ngsi-ld:<ds>:(?:<rest>)` |
| `join`, `joinLevel` | `joinLevel` ≤ configured maximum; remove embedded entities of other Datasets from the response (`inline` → Relationship keeps only the object ID, `flat` → entity removed) |
| `/types`, `/attributes` | Answered by the plugin from C3, with count queries limited to the Dataset; types without entities are left out |
| Writes | Every ID with the prefix; type known; body valid against C4. Batch: invalid entities go into the 207 result, valid ones go to Scorpio |
| `/temporal/**` with history off | 503 with an NGSI-LD problem detail |
| `POST /subscriptions` | Set the ID (C2); every `entities` entry with prefix in `id` or with `idPattern` set to the prefix (one entry per allowed type if only `watchedAttributes`); target in the allowlist and not in private or cluster ranges; anonymous: only create, `expiresAt` ≤ maximum |
| `GET/PATCH/DELETE /subscriptions/{id}` | Dataset in the ID = route; owner = `sub`, or manager (`DATASET_SUBSCRIPTION_MANAGE`, evaluated in `civitas/ngsild`, D10) |
| `GET /subscriptions` | Read from Scorpio, keep the IDs of the Dataset (and of the owner unless manager), paginate in the plugin |
| Blocked | `/csourceRegistrations`, `/entityMap`, `/jsonldContexts`, `/csourceSubscriptions` → 403 (also mapped in OPA). Exception since 2026-10-19: `GET /jsonldContexts/{id}` for the context IDs of the entity types of the Dataset (11.10, D1, D8) |

**Who decides (D10, 2026-10-22).** OPA (`civitas/ngsild/decision`, C11)
decides: the Dataset prefix of every ID (path, query, body, batch,
subscription, response, `GET /jsonldContexts/{id}`); the prefix of
`idPattern`; known entity type and attributes; own contexts only; `joinLevel`;
owner or manager; allowlist and resolved addresses of a notification target;
`expiresAt` and "anonymous: only create"; the switches for writes, history and
subscriptions; which entities a response may contain. The plugin: parses,
decodes and normalizes; rejects `;`, `%`, `\` in the path and bodies above the
limit; checks compact keys and the values against C4 (input validation, the
same rules as the Pipeline); checks the syntax of `idPattern` and rewrites it;
rewrites `@context`, `Link`, the subscription ID and the pause marker; removes
`NGSILD-Tenant`; resolves the host of a target; removes the denied entries
from batches and responses; answers `/types` and `/attributes`; fails closed.

### 11.5 Flow

```mermaid
flowchart LR
    C[Client] --> AX["APISIX route per API<br/>openid-connect, opa"]
    AX -->|"Permission (path + method)"| OPA[OPA]
    AX --> G["ngsi-ld-guard<br/>rules 11.4"]
    G -->|"facts + C3 (C11)"| OPA
    G -->|"checked request,<br/>count and lookup queries"| S[("Scorpio<br/>default tenant")]
    S --> DB[("PostgreSQL<br/>Operator")]
    S <--> K[Kafka SCRAM]
    S -->|"notifications<br/>egress policy"| T[Allowlisted target]
    P["Pipeline: PutNgsiLdEntity<br/>ID with Dataset, validation"] --> S
    CA["Config adapter"] -. "route + plugin config (C3)" .-> AX
    CA -. "PROVISION / PAUSE / UNPROVISION / RECONCILE" .-> S
    CA -. "rights of owners" .-> AR[authz-repository]
    FL["Flowable<br/>timer workflow"] -. RECONCILE .-> CA
```

Write through the API (flow 1):

```mermaid
sequenceDiagram
    participant C as Client
    participant A as APISIX (oidc, opa)
    participant G as ngsi-ld-guard
    participant O as OPA
    participant S as Scorpio
    C->>A: POST /entityOperations/upsert [P:1, P:2, W:9]
    A->>A: token valid, OPA: CREATE and UPDATE on Dataset P
    A->>G: request
    G->>G: parse; P:2 not valid against the schema → error entry
    G->>O: civitas/ngsild/decision: P:1, W:9 + C3
    O-->>G: P:1 allowed, W:9 denied (other Dataset)
    G->>S: upsert [P:1]
    S-->>G: result
    G-->>C: 207 with results for P:1, P:2, W:9
```

Subscription with owner (flow 2): the plugin sets the ID with Dataset and
`sub` and resolves the target; OPA checks the target and the expiry (D10);
then the plugin forwards the request.
Notifications go from Scorpio directly to the target.

Lifecycle (flow 3): unrelease removes the route (API gone) and calls PAUSE;
release calls PROVISION and the next RECONCILE resumes valid subscriptions;
removing the Data storage or deleting the Dataset calls UNPROVISION.

RECONCILE (flow 4):

```mermaid
sequenceDiagram
    participant F as Flowable timer
    participant N as Adapter ngsild
    participant S as Scorpio
    participant B as portal-backend
    participant R as authz-repository
    F->>N: RECONCILE (every reconcileInterval)
    N->>S: list subscriptions (pages)
    N->>B: state of the Datasets (released, open data)
    loop each subscription
        N->>N: Dataset and owner from the ID
        alt Dataset not released
            N->>S: deactivate
        else anonymous and open data ended, or expired
            N->>S: delete
        else owner has no DATASET_PAYLOAD_READ
            N->>R: user context of owner
            N->>S: deactivate
        else paused by the platform and valid again
            N->>S: activate
        end
    end
```

The adapter marks the subscriptions it deactivated, so that RECONCILE does
not activate a subscription that the client paused itself (🔍 how: a
platform-owned value in the subscription, e.g. in `description`, or a list
in the adapter; decide in #2548).

### 11.6 Architecture check

| ADR / principle | How the design follows it |
|---|---|
| ADR 014 API management | All access through APISIX ✅ |
| ADR 023, 032 authorization | ✅ since D10: the plugin is the PEP, OPA decides every rule in Rego, decisions in the OPA decision log |
| ADR 044 authorization | **Deviation, approved** 2026-10-22, see 11.0 (Q9): the gateway plugin parses the body and gives the facts to OPA |
| ADR 031 orchestrated saga | Adapters only execute commands; the timer workflow is in the orchestrator ✅ |
| ADR 038 platform scope | NGSI-LD broker is in scope; the database may come from the Operator ✅ |
| ADR 039, 040 Dataset API | Path and standard enum `NGSI_LD` ✅ |
| ADR 043 Kafka SASL/SCRAM | **Deviation**, postponed (Q10, 2026-10-21): Scorpio uses the plain internal listener of the other components until civitas-core-deployment#333 brings authentication and ACLs to the platform Kafka |
| ADR 024 Linkerd | Scorpio in the mesh; notifications leave the mesh to the internet through the egress policy |
| ADR 034 logging | Plugin logs technical errors as JSON, without `sub` and query values, never payloads; decisions in the OPA decision log (D10) |
| ADR 045, 048 JSON Schema 2020-12 | Validation schemas ✅ |
| ADR 047 NiFi, ADR 052 Model Forge | Pipelines write; schemas are pulled through the saga ✅ |
| ADR 012 deployment | Helm chart in the Helmfile ✅ |
| Principle 7 standard before custom | Tension: the plugin is custom code that parses security-relevant input; the rules are in Rego (D10) → part of the ADR |
| Principle 9 consistency | Tension: Lua is new → part of the ADR; plugin kept small. The rules are in Rego like the rest of the platform (D10) |
| Principle 10 multi-tenancy, AR-1 | Tension: one broker tenant for all Datasets → ADR, threat check, tests on every boundary rule |

### 11.7 Threat check

| Entry point or flow | Who reaches it | Attacker gains | Control |
|---|---|---|---|
| NGSI-LD API (all operations) | Internet, anonymous for open data | Data of other Datasets | OIDC, OPA Permission, plugin prefix rules on path, query, body and response (11.4); tests for every rule (W-1, W-3, AR-16) |
| Encoded or unusual paths and IDs | Internet | Bypass of the prefix check (lesson C1 of the full variant) | Decide only on the normalized and decoded path; reject `;` path parameters (W-12) |
| `idPattern` | Internet | Regex that leaves the Dataset | Rule 11.4; tests with alternation and groups (W-12) |
| JSON-LD keys and `@context` | Internet | Hidden members, foreign terms, loading of foreign URLs | Only compact known keys; only own contexts (W-12, W-15, W-16) |
| `join` | Internet | Embedded entities of other Datasets | Response filter; `joinLevel` limit (W-13) |
| Subscriptions | Logged-in and anonymous clients | SSRF, foreign subscriptions, flood | Allowlist, no private or cluster ranges, egress NetworkPolicy, owner in ID set by the plugin, maximum lifetime for anonymous (W-16, AR-14) |
| `NGSILD-Tenant` header | Internet | New databases, data outside the shared tenant | Header removed (W-12) |
| Scorpio port inside the cluster | Pods | Bypass of the gateway | NetworkPolicy: only APISIX, NiFi, config adapter (AR-16) |
| Plugin → OPA decision (C11) | Plugin only | Wrong facts, when the parser reads a request differently from Scorpio | Same token as the request; internal network; parser tests with the attack list; fail closed (503) (D10) |
| Adapter → authz-repository, Scorpio | Adapter only | — | Internal network, service accounts |
| Large bodies and batches | Internet | Memory exhaustion in APISIX | Body size limit, batch size limit (W-13) |
| Decisions | — | Missing audit | OPA decision log of every decision, input without values, owner part masked (L-2, ADR 032, D10) |

TR-03187 level 1: W-1, W-3, W-12, W-13, W-15, W-16, W-20, AR-14, AR-16,
L-2, CT-1 to CT-5 (Scorpio image and chart). Review by the security
architect is required (new plugin mechanism, authorization change, separation
of Datasets).

### 11.8 Test approach

| AC | Level | Note |
|---|---|---|
| AC-1, AC-2 | Helm template tests, manual UAT | Default values; database only from values |
| AC-3, AC-4 | Integration (portal-backend) | |
| AC-5, AC-6 | Unit (processor), integration (NiFi in dev environment) | |
| AC-7 to AC-13, AC-39 to AC-42 | Unit (Rego: every rule of `civitas/ngsild`; Lua: parser, normalization, `idPattern` syntax, filter execution, OPA call and fail closed), integration (APISIX + Scorpio in dev environment), E2E | Every rule with an allowed and a blocked Rego test (D10); OPA mapping with Rego tests |
| AC-14 to AC-20 | Unit (Rego: write rules; Lua: parser, values against C4; schema generator in Java), integration, E2E | Allowed and blocked for each Payload Permission |
| AC-21 to AC-23 | Integration, E2E | History on and off |
| AC-24 to AC-32 | Unit (Rego: owner, manager, allowlist, private ranges, lifetime; Lua: ID, DNS resolution), integration, E2E | Manager allowed and blocked; anonymous allowed and blocked |
| AC-33 to AC-38 | Unit (adapter), integration (saga), E2E, manual UAT | RECONCILE with a short interval in tests |

Security tests: the attack list of the verify report of the full variant
(encoded paths, key forms, loopback targets) as automated regression tests
for the plugin.

### 11.9 Merge plan

| Order | Work item | Changes | Leaves for the next | `develop` after the merge |
|---|---|---|---|---|
| 0 | — | ADR draft to the architecture board; PoC: PS2d (`idPattern`), Q8 (size of C3 in etcd), Scorpio with Kafka SCRAM | Decision, measurements | unchanged |
| 1 | civitas-core-deployment#397 | Helm: Scorpio, APISIX custom plugin mount (empty plugin allowed), values C7 | Running broker when enabled | NGSI-LD off; nothing visible |
| 2 | #2542 | `@context` endpoint, attribute types, schema generator (C4), ID rule (C1) | C1, C4 | Contexts readable; nothing else visible |
| 3 | #2543 | Sink type, portal panel, NiFi stage and processor (C6), adapter PROVISION, saga steps | Entities in Scorpio | Pipelines fill an NGSI-LD Data storage; no API. Only when NGSI-LD is enabled |
| 4 | #2544 | Plugin as PEP (D10): parser, OPA call (C11), package `civitas/ngsild` with the read rules; route with C3, OPA mapping, named API standard, frontend API page | Plugin skeleton, C3, C11 | Read API works. **Needs the ADR decision** |
| 5 | #2545 | Plugin write rules and validation | — | Write API works |
| 6 | #2546 | Temporal paths in plugin and OPA, history switch in C3 | — | Temporal API works when history is on |
| 7 | #2547 | Subscription rules (C2), allowlist in portal, Permission and Role defaults | C2 | Subscriptions work; lifecycle not yet complete: an unreleased Dataset keeps sending notifications until #2548 |
| 8 | #2548 | PAUSE, UNPROVISION, RECONCILE, timer workflow | — | All lifecycle ACs |

D10 (2026-10-22): the rules of #2542 (context ID), #2545, #2546 and #2547 move
to `civitas/ngsild` before #2544 is merged. All of them are in MR !976.

Between #2547 and #2548 the lifecycle of subscriptions is incomplete. This is
acceptable because NGSI-LD is off by default and the work is local; if the
work items go to `develop` separately, #2547 and #2548 must be merged
together or #2547 must stay behind `ngsild.enabled`.

### 11.10 Design addendum (2026-10-19): #2549, `@context` access (Q20, R-50), Data storage nodes of one type

Input: decisions D1 to D7 of 2026-10-19 (Decision log), code of `feat/ngsi-ld-lean` at
`c3601f01d`. This addendum changes 11.1 to 11.9 where it says so; everything else stays.

**Scope.**

- **#2549:** the Pipeline sink sets `observedAt` from `dateObserved` (AC-47, AC-48).
- **R-50 / Q20 (#2542):** the `@context` of a Data structure version has the access rules of the
  Dataset (AC-3).
- **IRI namespace (#2542):** the namespace of the terms no longer depends on the version or on the
  API domain.
- **Data storage nodes (#2543):** several NGSI-LD Data storage nodes of one Dataset may have the
  same entity type, and they must use the same Data structure version. R-30 is dropped.

#### Affected components

| Area | Component | Change |
|---|---|---|
| portal-backend | `NgsiLdContextService` | Namespace of the terms = logical Data structure URN (the versioned URN without the version part) + `#`, no API base URL (D2). Context links of a named API point to the `jsonldContexts` path of this named API (D1) |
| portal-backend | `NgsiLdContextController`, `security.permit-paths` | The endpoint `/v1/contexts/{id}` (D8) stays, without authentication, **for cluster-internal callers only** (Scorpio, NiFi, guard plugin). The response is no longer `Cache-Control: public` |
| portal-backend | `DataSinkService` | `validateUniqueNgsiLdEntityType` is removed (D5). New check: all NGSI-LD Data storages of one Dataset with the same entity type use the same Data structure version (D6); otherwise 409 with a clear message |
| portal-frontend | NGSI-LD panel, named API page | Shows the error of D6. Shows the context links of the named API (new path) |
| apisix | `ngsi-ld-guard` | Answers `GET …/jsonldContexts/{id}` itself (D1, D8). Accepts and rewrites context URLs only in `@context` members and `Link` header values, never in other strings (also fixes R-7) |
| authz | OPA data, Rego tests | `GET jsonldContexts/{id}` on an NGSI-LD route maps to READ (open data: anonymous allowed). `GET jsonldContexts` (list), POST and DELETE stay denied |
| config-adapter | `config-adapter-apisix` (guard configuration C3) | Context URLs for each entity type in the internal form; the plugin builds the public form from the route itself |
| config-adapter | `config-adapter-nifi` (`NgsiLdSinkStage`) | Sets `Observed At Field` = `dateObserved` only when the Data structure version has `dateObserved` as String with format `date-time` (D3) |
| nifi-extensions | `PutNgsiLdEntity`, `EntityMapper` | `Observed At Field`: the field stays an attribute; its value is converted to UTC for `observedAt`; `observedAt` on every attribute of the record (D3). Ready NGSI-LD entities (AC-58) keep their own `observedAt` (D4) |
| helm, dev-environment | APISIX routes | The public route `/v1/contexts/*` becomes a deny route (404, no upstream) with a priority above the portal-backend route `/v1/*` (D7). NetworkPolicy of portal-backend allows Scorpio, NiFi and APISIX (civitas-core-deployment#397) |

#### Contracts

All changes are inside one release (components are released together); no backward compatibility
is needed. Nothing of it is released yet.

| # | Contract | Change |
|---|---|---|
| C3 | Guard plugin configuration | The context URL of each entity type is given in the internal form. The plugin accepts a context URL from a client when it is the internal form or the public form of a context ID of the Dataset below **any** named NGSI-LD API of the same Dataset (pattern: `<api base>/v1/datasets/<own Dataset>/<any slug>/ngsi-ld/v1/jsonldContexts/<URN>:<own entity type>`, D8). In responses it writes the public form of its own route |
| C6 | NiFi `PutNgsiLdEntity`, property `Observed At Field` | Meaning changed: the field stays an attribute; its value must be a date-time (shared format rules, `t/format-cases.json`); `observedAt` = the value in UTC. Unset: no `observedAt` |
| C8 | Public API path | New: `GET https://api.<domain>/v1/datasets/{datasetId}/{slug}/ngsi-ld/v1/jsonldContexts/{id}` ("Serve @context", GS CIM 009). `{id}` = `<Data structure version URN>:<entity type>` of an entity type of the Dataset (D8). Other IDs: 404. Response `application/ld+json`, `Cache-Control: private` |
| C9 | Term IRIs (new, written down) | `<logical Data structure URN>#<term>` for the entity type and each attribute of the Data structure; each is an explicit term (D8). Exception (D9): a name that the core context defines keeps its core IRI and gets no own term; member names of NGSI-LD are no attributes, and an entity type is never a core term. No own `@vocab`: the core context comes last and its `@vocab` wins, so a term that is not in the context expands to the NGSI-LD default namespace. Stable across versions and API domains. The same Data structure in two Datasets gives the same IRIs |
| C10 | Internal context endpoint (new, written down) | `http://<portal-backend service>/v1/contexts/{id}` (D8), without authentication, only AVAILABLE versions (AC-4). Never reachable through APISIX (deny route, test). **Replaced by D11 (2026-10-22):** the context backend serves the documents (C12, 11.11); this endpoint goes |

#### Data and migration

- No new table and no new column. R-30 is dropped (D5).
- Term IRIs change (D2). NGSI-LD is not released, so there is no migration. In the dev
  environment the broker data must be deleted and written again.
- Existing Data storages: none in production. In the dev environment a Dataset with two nodes of
  one type and different versions is rejected at the next save (D6).

#### Flow

```mermaid
sequenceDiagram
    participant C as Client
    participant A as APISIX (oidc, opa)
    participant G as ngsi-ld-guard
    participant B as portal-backend (internal)
    participant S as Scorpio
    C->>A: GET …/ngsi-ld/v1/jsonldContexts/{id}
    A->>A: OPA: READ on the Dataset (anonymous only for open data)
    A->>G: request
    G->>G: ID is a type of this Dataset? else 404
    G->>B: GET /v1/contexts/{id} (cluster-internal)
    B-->>G: @context (AVAILABLE only)
    G-->>C: 200 application/ld+json, private
    Note over C,S: Writes and queries: the client sends the public URL;<br/>the plugin rewrites only @context and Link to the internal URL;<br/>Scorpio loads it from portal-backend directly.
    C->>A: GET /v1/contexts/{id} (old public path)
    A-->>C: 404 (deny route)
```

#### Architecture check

| ADR / principle | How the addendum follows it |
|---|---|
| ADR 023, 032, 044 | OPA decides READ for the context path; until D10 the plugin decided that the URN belongs to the Dataset; since D10 (2026-10-22) OPA decides it too (11.0). No authorization logic outside OPA |
| ADR 039, 040 Dataset API | The context is part of the named API path ✅ |
| ADR 014 API management | Public access only through APISIX; the internal endpoint is blocked at the gateway ✅ |
| Principle 7 standard before custom | Standard endpoint `jsonldContexts/{id}` instead of an own path ✅ |
| Q14 (decided 2026-10-22, D11) | A separate context backend on NGINX serves the context, for Scorpio directly and for clients through the named API. Design in 11.11 |

#### Threat check

| Entry point or flow | Who reaches it | Attacker gains | Control |
|---|---|---|---|
| `GET …/jsonldContexts/{id}` | Internet; anonymous for open data | The model of a Dataset without read access | OIDC, OPA READ on the Dataset; plugin: the ID must be an entity type of the Dataset, else 404 (W-1, W-3) |
| Old path `/v1/contexts/*` through APISIX | Internet, logged-in users | All published models | Deny route with higher priority; automated test with and without login (W-1, AR-16) |
| Internal `/v1/contexts/*` | Pods in the cluster | Published models | NetworkPolicy of portal-backend; only AVAILABLE versions; models are metadata, no payload (AR-16) |
| Context URL rewrite | Internet | SSRF through a rewritten notification URL (R-7) | Rewrite only in `@context` members and `Link` values (W-12, W-16) |
| `dateObserved` from a source | Data source | Wrong or invalid `observedAt`, broker 400 for a whole batch | Format check before the write; invalid → that record to failure (W-12) |

TR-03187 level 1: W-1, W-3, W-12, W-16, AR-16.

#### Test approach

| AC / rule | Level | Note |
|---|---|---|
| AC-3 | Unit (plugin: own URN, foreign URN, unknown URN), Rego (allowed and blocked: READ, no READ, anonymous on open and not open data), integration (smoke test: context through the named API) | Replaces the public-route check |
| AC-4 | Unit (portal-backend), smoke | Draft version → 404 at `jsonldContexts` too |
| Deny route (D7) | Smoke test, Helm template test | `/v1/contexts/*` 404 with and without login |
| D2 IRIs | Unit (`NgsiLdContextService`), integration | Same IRIs for 1.0 and 1.1 of one Data structure; no API base URL in the document. With R-48: release with 1.1 keeps the entities of 1.0 visible |
| R-7 | Unit (plugin) | A notification URL with the public base is not rewritten |
| D6 | Unit and integration (portal-backend), frontend unit | Same type and same version: allowed; same type and other version: 409; two Pipelines with own nodes of one type: allowed |
| AC-47 | Unit (`EntityMapper`, `NgsiLdSinkStage`), smoke | `dateObserved` stays; `observedAt` on every attribute; `+02:00` → UTC |
| AC-48 | Unit, smoke | No `dateObserved` value, no `dateObserved` attribute, `dateObserved` without format `date-time`: no `observedAt`, record stored |
| Invalid `dateObserved` | Unit | Record to failure with the reason; the other records of the batch are written |
| D4 | Unit (`EntityMapper` for ready entities, plugin) | Own `observedAt` kept, not added, not converted |

#### Merge plan

- D1, D2, D5 to D7 belong to #2542, #2543, #2544 and #2545 and go into MR !976.
- #2549 needs #2543 and #2546. Recommendation: its own MR after !976. NGSI-LD is off by default,
  so `develop` stays usable between the two MRs. Before #2549, Pipeline writes have no
  `observedAt` (AC-48 behaviour).
- civitas-core-deployment#397 gets the deny route and the portal-backend NetworkPolicy (D7).

### 11.11 Design addendum (2026-10-22): context backend (Q14, D11)

Input: D11 and D12 to D16 (Decision log), code of `feat/ngsi-ld-lean` (working tree of
2026-10-22) and civitas-core-deployment branch `feat/397-scorpio-ngsild`. This addendum changes
11.1 to 11.10 where it says so; everything else stays. It replaces the portal-backend endpoint
`/v1/contexts/{id}` (C10) and the internal APISIX route `ngsild-contexts-internal` as the
source of the `@context` documents.

#### Affected components

| Area | Component | Change |
|---|---|---|
| helm | new component `context-backend` (civitas-core-deployment) | NGINX from a pinned upstream image without root (D15), configuration from a ConfigMap. One replica, PVC (ReadWriteOnce) for the documents, emptyDir for temporary files, `readOnlyRootFilesystem`. Read listener and write listener (C12). Basic Auth for the write listener from a generated Secret. NetworkPolicy (C12). On only when NGSI-LD is on |
| helm | `scorpio`, `nifi`, `apisix`, `config-adapters` | Scorpio egress to the read listener instead of APISIX:9080. Remove the route `ngsild-contexts-internal` and its plugin configuration. The three context base values point to the read listener. New values for config-adapter-ngsild: write URL and Secret of the context backend. The deny routes `portal-contexts-deny*` stay (defence in depth) |
| portal-backend | `DataSetSagaPublisher`, `NgsiLdContextService`, `NgsiLdContextController`, `security.permit-paths` | The release payload carries the finished `@context` document for each NGSI-LD sink (C13, D12). Remove the controller and the permit path `/contexts/**`; the builder stays. `contextLinks` (public `previewUrl` links) stay |
| config-adapter | `config-adapter-ngsild` | New context client (WebDAV over the existing OkHttp client). `PROVISION` writes the folder of the Dataset; `PAUSE` and `UNPROVISION` delete it; `RECONCILE` deletes the folders of Datasets that are not released (D14), not before the grace period (D17). `ScorpioClient.patchSubscription` maps to the internal URL with the Dataset folder |
| config-adapter | `config-adapter-flowable` (`dataset-create.bpmn`) | The NGSI-LD steps `PROVISION` and `PRUNE` move before `CREATE_ROUTE` (D13). Compensation of `PROVISION`: delete the folder |
| config-adapter | `config-adapter-apisix` (C3), `config-adapter-nifi` (sink stage) | The internal context URL contains the Dataset folder: `<read base>/<datasetId>/<URN>:<type>` |
| apisix | `ngsi-ld-guard` | `serve_context` reads the document from the read listener (internal URL of C3, unchanged code path). A 404 for an ID that C3 names is a fault of the backend: answer 502 and log an error (D14) |
| nifi-extensions | `PutNgsiLdEntity` | No change; the property gets the new URL form |
| authz | Rego | No change: OPA decides `GET …/jsonldContexts/{id}` as before (AC-3, AC-12) |
| dev-environment | `ngsi-ld/docker-compose.yml`, `apps/docker-compose.yml`, `smoke-test.sh` | NGINX context backend with the same configuration; context base values; smoke test checks the folder after release and unrelease |

#### Contracts

| ID | Contract | Change | Compatible |
|---|---|---|---|
| C12 | Context backend (new) | **Read listener** (cluster-internal HTTP): `GET` and `HEAD /<datasetId>/<URN>:<type>` → the document, `Content-Type: application/ld+json`; every other method 405; no directory listing; unknown path 404. Reachable from APISIX, Scorpio and NiFi only. **Write listener** (cluster-internal HTTP, Basic Auth): `PUT` of a document (the folder is created with it), `DELETE /<datasetId>/` (the folder with its documents), `GET /` as a JSON listing of the folders for `RECONCILE`. Reachable from config-adapter-ngsild only. Path segments: Dataset ID as UUID, context ID as `NgsiLdContextId`; the adapter rejects other values before the call | New |
| C13 | Saga payload of a release (portal-backend → config adapters) | Each NGSI-LD sink carries its context ID and the `@context` document as JSON | Not needed: one release for all components |
| C3 | Guard plugin configuration | `context_internal_base` = `<read base>/<datasetId>`; `context_url` of each entity type below it. The public form does not change | Not needed (same release) |
| C10 | Internal context endpoint of portal-backend | Removed | Not needed: no external caller |
| C8 | Public `GET …/jsonldContexts/{id}` | No change for clients | Yes |
| Helm | `context-backend` values | Image, PVC size and storage class, resources; on with NGSI-LD. Context base values of the config adapters are set by the chart from the service name, not by the Operator | New, secure default |

#### Data and migration

- Stored: one JSON-LD document for each entity type of each released Dataset with an NGSI-LD
  Data storage, on the PVC of the context backend. The content is derived from AVAILABLE Data
  structure versions and does not change while the Dataset is released (AC-3). Documents of
  several Datasets with the same version are copies.
- Source of truth: portal-backend. The PVC needs no backup; a lost PVC is repaired by unrelease
  and release of the affected Datasets (operator note, D14).
- Availability: Scorpio caches each loaded `@context` in memory (Scorpio 6.0.1, expiry 20 min
  after the last access). A short restart of the context backend affects only requests with a
  context that is not in the cache: Scorpio answers 503 `LdContextNotAvailable`, the NiFi sink
  sends the record to retry.
- Upgrade: NGSI-LD was not released before, so there is no existing data to migrate. Before the
  first release with NGSI-LD on, no Dataset has a folder; the release saga writes it.

#### Flow

```mermaid
sequenceDiagram
    participant P as portal-backend
    participant F as config-adapter (saga)
    participant N as config-adapter-ngsild
    participant B as context backend (NGINX)
    participant A as APISIX + guard
    participant S as Scorpio
    participant C as Client
    P->>F: release Dataset P (payload with @context documents, C13)
    F->>N: PROVISION
    N->>B: PUT /P/<URN>:<type> (write listener, Basic Auth)
    F->>A: CREATE_ROUTE
    F->>F: DEPLOY_PIPELINES
    C->>A: GET …/jsonldContexts/<URN>:<type> (OIDC)
    A->>A: OPA: READ on P, ID belongs to P
    A->>B: GET /P/<URN>:<type> (read listener)
    B-->>C: @context
    C->>A: POST /entities (Link: public URL)
    A->>S: Link: internal URL
    S->>B: GET /P/<URN>:<type> (read listener)
    Note over F,B: Unrelease: DELETE_PIPELINES, DELETE_ROUTE, PAUSE → DELETE /P/
    Note over N,B: RECONCILE: GET / → folder of a Dataset that is not released → DELETE
```

#### Architecture check

| ADR or principle | How the design follows it |
|---|---|
| Q14 (Architecture board, 2026-10-22) | New component as decided; no own ADR (Q24) |
| ADR 023, 032, 044 | No new decision point. OPA decides the public read as before; the read listener has no authorization of its own and is reachable only inside the cluster from three components |
| Least privilege, defence in depth | Write access only for config-adapter-ngsild, with credentials and NetworkPolicy; portal-backend loses an endpoint without authentication; the deny route stays |
| Secure defaults | Off with NGSI-LD; no listing on the read listener; methods limited per listener |
| Container image and deployment guidelines | Pinned digest, no root, `readOnlyRootFilesystem`, default-deny NetworkPolicy (D15) |
| One release for all components | C3, C10 and C13 change without compatibility |

#### Threat check

| Entry point or flow | Who can reach it | What an attacker gains | Control |
|---|---|---|---|
| Write listener | config-adapter-ngsild only (NetworkPolicy) | Changed `@context` → wrong term mapping for writes and reads of a Dataset; deleted folder → writes fail | NetworkPolicy, Basic Auth from a generated Secret, only `PUT`, `DELETE` and the listing; path segments checked in the adapter; no TLS inside the cluster, as for the other internal services (TR-03187: secrets not in code, least privilege) |
| Read listener | APISIX, Scorpio, NiFi (NetworkPolicy) | The data model of any released Dataset, also without READ on it | NetworkPolicy; no listing; clients reach documents only through the named API with OPA READ (AC-3); the deny route keeps `/v1/contexts/*` closed |
| Saga payload (C13) | Kafka of the platform | As before; the document is the same content that the inlined model already carries | Existing Kafka controls (Q10 open) |
| Lost or emptied PVC | Operator, fault | Context 502 on the named API, broker writes fail | Plugin logs an error; operator note: unrelease and release |

#### Test approach

| What | Level |
|---|---|
| AC-3, AC-12 | Unchanged tests; smoke test against the context backend |
| AC-4 | Unit (portal-backend: no document for a DRAFT version in the payload); plugin: ID not in C3 → 404 |
| C12 read listener | Smoke and Helm policy test: GET allowed; PUT, DELETE and listing blocked |
| C12 write listener | Integration (adapter context client against NGINX in Testcontainers): with credentials allowed, without or with wrong credentials 401; NetworkPolicy test: another pod blocked |
| D13 release order | Unit (BPMN): failed write → release fails, compensation deletes the folder, no route |
| Unrelease, delete | Unit and smoke: folder gone after unrelease and after delete |
| D14 RECONCILE | Unit: folder of a Dataset that is not released or unknown → deleted; released → kept |
| D17 grace period | Unit: folder of a Dataset that is not released, younger than the grace period → kept; older → deleted; no modification time → kept; setting missing → `PT5M` |
| D14 plugin | Unit: backend 404 for an ID in C3 → 502 and error log |
| C3, NiFi URL | Unit (config adapter): internal URL contains the Dataset folder |

#### Merge plan

- The platform part goes into MR !976 with #2544. The deployment part (component
  `context-backend`, values, NetworkPolicies, removal of `ngsild-contexts-internal`) goes into
  civitas-core-deployment MR !378, with the change of `APISIX_NGSILD_OPA_POLICY`.
- Both MRs belong to the same release; NGSI-LD stays off by default, so `develop` of each
  repository stays usable between the two merges.

## 12. Implementation notes

Branch `feat/ngsi-ld-lean`. All eight work items were built together in one branch, in parallel
work packages against the design in section 11. The sub-sections below map the
work to the work items. Integration test: `dev-environment/ngsi-ld/smoke-test.sh` (two Datasets,
see 12.9).

### civitas-core-deployment#397

Built 2026-10-19 in civitas-core-deployment, branch `feat/397-scorpio-ngsild` from `origin/develop`
(`28f4521`), not committed yet. It replaces the earlier rule "Helm only in the dev environment"
(Decision log 2026-10-15) for this work item.

What was built, by component:

| Component | Change |
|---|---|
| `scorpio` (new) | Own chart `charts/scorpio`: Deployment, Service, ServiceAccount without API token, PDB. Non-root, read-only root FS, `/tmp` emptyDir, startup/readiness/liveness on `/q/health/*`, preStop sleep, rolling update `maxUnavailable: 0`. Production 2 replicas with PDB, development 1 replica without PDB. Scorpio env: database (`DBHOST`…`DBPASS` from the Secret), Kafka (`BUSHOST`, `BUSPORT`), topics `civitas.scorpio.*`, `SCORPIO_HISTORY_AUTORECORDING`. Values in `scorpio.scorpio.*`: `history.enabled` (`true`), `kafka.topicPrefix`, `subscriptions.anonymousMaxLifetime` (`PT1H`), `subscriptions.reconcileInterval` (`PT1M`), `query.maxJoinLevel` (`1`) |
| `scorpio` database | `databases.yaml`: database `ngsild` with PostGIS in the platform PostgreSQL, role without superuser and without `CREATEDB`; Secret `db-ngsild`. External database: `databases.ngsild.embedded: false` and the host name (README) |
| `scorpio` NetworkPolicies | Ingress to Scorpio only from APISIX, NiFi, config adapter. Egress (`scorpio-egress`): DNS, platform PostgreSQL, Kafka, APISIX gateway (`@context`), and 0.0.0.0/0 and ::/0 on 80/443 without private, shared, loopback, link-local and reserved ranges. Policies in the namespaces of Kafka, PostgreSQL and authz that admit Scorpio and the config adapter (RECONCILE reads authz-repository). Linkerd variants, including egress to the control plane |
| `apisix` | Only with the component: the full default plugin list of APISIX 3.18 (`components/apisix/default-plugins.yaml`) plus `ngsi-ld-guard`, `customPlugins` with `extra_lua_path` and no ConfigMap. Init container `install-ngsi-ld-guard` copies the plugin out of the image `images.apisix.ngsiLdGuard` (platform registry) into the emptyDir `apisix-custom-plugins`, mounted read-only at `/usr/local/apisix/custom_plugins` (Q22, P1) |
| `scorpio` APISIX route | `ngsild-contexts-internal`: `/v1/contexts/*` on the cluster-internal host `apisix-gateway.<apisix namespace>.svc.cluster.local` to portal-backend. GET and HEAD only; removes `Authorization`, `X-Userinfo`, `X-Access-Token`, `X-Allowed-*` |
| `portal` APISIX routes | Always (also with NGSI-LD off): deny routes for `/v1/contexts/*` without host, on `portal.` and on `management.`, priority 100, `fault-injection` abort 404 (D7) |
| `portal` | `CIVITAS_NGSILD_ENABLED=true` only with the component |
| `config-adapters` | Only with the component: `NGSILD_SCORPIO_URL`, `NGSILD_HISTORY_ENABLED`, `NGSILD_RECONCILE_INTERVAL`, `NGSILD_AUTHZ_USER_CONTEXT_URL`, `NGSILD_PORTAL_DATASET_STATE_URL`, `APISIX_NGSILD_*` (broker URL, internal context base, OPA URL and policy, history, anonymous max lifetime, max joinLevel, `RESOLVE_TARGETS=true`), `NIFI_NGSILD_BROKER_URL`, `NIFI_NGSILD_CONTEXT_INTERNAL_BASE`. Without the component no variable is set |
| tests | `tests/test_environments_config.py`: 6 template tests — off by default (AC-1), deny routes, on with the platform database (AC-2, history, one value for several consumers, plugin list, internal route; Q22: both images from the platform registry, init container and read-only plugin volume, no ConfigMap with plugin code, preStop sleep action), NetworkPolicies, external database with history off |

Checked: the 13 tests of `tests/test_environments_config.py` pass (again after Q22, 2026-10-20);
a mutation (deny priority 5) fails the deny test. `helmfile template` and `helmfile lint` (local)
pass. Kyverno (`.ci/policies/verify-kyverno-policies.sh`) with `scorpio` in the components:
`scorpio` and `apisix` pass local and production without findings. Pre-commit hooks pass except
prettier (not run, no Node.js on the machine). With NGSI-LD off, the render differs from
`develop` only in the deny routes and the unique host list. **Not checked:** no deployment to a
cluster (AC-2 live, CNI behaviour of the egress policy, Linkerd egress). The two images were not
built (no Docker on the machine): the Dockerfiles, the CI jobs and the `resty` test job of the
plugin did not run. The Scorpio image is distroless; the chart therefore uses the `sleep` action
of Kubernetes for preStop (Kubernetes 1.30 or later).

Deviations from the design and the notes:

1. **Switch.** The component `scorpio` in the list of components switches NGSI-LD on, not a value
   `ngsild.enabled` (C7). The other components test `has "scorpio" .Values.components`. The
   settings are in `scorpio.scorpio.*`, not `ngsild.*`. Reason: the repository switches optional
   components this way, and databases, secrets and NetworkPolicies are collected only for listed
   components, so "off" adds nothing.
2. **Images (Q22, decided 2026-10-20: S1 and P1).** `images.scorpio.scorpio` and
   `images.apisix.ngsiLdGuard` point to the platform registry (`.../civitas-core-platform/scorpio`
   and `.../ngsi-ld-guard`). The tag is `develop` until the first release that publishes the two
   images; the release owner then sets the release version, like for the other platform images.
   Until the platform branch below is merged, the two images do not exist, and a deployment with
   the component `scorpio` cannot pull them (NGSI-LD is off by default). The upstream image
   (interim of 2026-10-19) is removed.
3. **Kafka (Q10 postponed 2026-10-21, ADR 043, civitas-core-deployment#333).** Plain internal listener, no SASL/SCRAM and no KafkaUser, decision
   of the developer 2026-10-19. The platform Kafka has no authenticated listener today; other
   components use the same listener.
4. **Plugin (Q22, P1).** The init container `install-ngsi-ld-guard` copies the Lua files from the
   plugin image into the emptyDir `apisix-custom-plugins`; APISIX mounts it read-only. The
   placeholder plugin and the ConfigMap (`extraDeploy`) of 2026-10-19 are removed. The plugin still
   needs the shared dict `ngsi-ld-guard-locks` for anonymous subscription creates; the deployment
   does not declare it (Q18: no limit on the number), so these creates get 503 (fail closed) until
   the plugin drops the lock (follow-up below). *Done 2026-10-20 in civitas-core-platform (R-46):
   the plugin has no lock and needs no shared dict; the deployment needs no change.*
5. **D7 changed.** portal-backend stays reachable only from APISIX. Its NetworkPolicy works per
   port, and portal-backend trusts the `X-Allowed-*` headers: with ingress from NiFi, a Pipeline
   (for example with the HTTP connector) could forge them. Decision of the developer 2026-10-19:
   Scorpio, NiFi and the plugin load the `@context` through a cluster-internal APISIX route. The
   internal context base is `http://apisix-gateway.<apisix namespace>.svc.cluster.local/v1/contexts`.
   The developer asked for authentication on that route; Scorpio loads a `@context` without
   credentials, so the route has no token check. It removes the identity headers and allows
   GET and HEAD only. **To confirm by the developer; record in the Decision log by `/refine-spec`
   (also touches Q14).**
6. **Deny routes.** Three routes instead of one, because APISIX matches routes with a host before
   routes without a host: no host (priority above `portal-backend-internal`, 1), `portal.` and
   `management.` (above 10). `fault-injection` instead of `serverless-pre-function`. Always on.
7. **Plugin list.** With NGSI-LD on, APISIX gets an explicit plugin list; it must be updated with
   every APISIX update. Without NGSI-LD nothing changes.
8. **Ingress hosts of APISIX** are now unique. Needed because the deny routes add hosts a second
   time; it also removes the existing duplicate `portal.` host.
9. **Not passed:** the maximum number of anonymous subscriptions (Q18 removed it). Rate limiting
   (G-8) is not built; the README tells the Operator to add a global rule.
10. **Section 8** still says "history on/off (off)" and "maximum number of anonymous
    subscriptions (100)"; built per D-e and Q18 (on, no number). Section 8 to correct by
    `/refine-spec`.

Follow-up work found (proposals for work items):

- Done for Q22 (2026-10-20): civitas-core-platform branch `feat/ngsild-release-images` (from
  `d11e75aed`, not committed): `scorpio/Dockerfile` and `README.md` (source commit `59675831`
  checked with SHA-256, Maven build on the build platform, runtime
  `gcr.io/distroless/java21-debian12:nonroot` pinned by digest), `.gitlab/ci/scorpio.yml`;
  `apisix-plugins/ngsi-ld-guard/Dockerfile` and `.dockerignore` (alpine pinned by digest, files
  444, user 1000), `.gitlab/ci/apisix-plugins.yml` (rules tests with `resty` in
  `apache/apisix:3.18.0-ubuntu`, then build, Trivy scan, publish with `$REVISION`, SBOM);
  includes in `.gitlab-ci.yml`; the Helm section of the plugin README. Merge it into `develop` before
  the deployment branch, so that the `develop` images exist.
- civitas-core-platform (#2547): the plugin still takes the lock `ngsi-ld-guard-locks` around the
  count of anonymous subscriptions, which Q18 removed. Remove the count and the lock, or the
  deployment declares the shared dict. — Done 2026-10-20 (R-46): count and lock removed.
- Release owner: set the tags of `images.scorpio.scorpio` and `images.apisix.ngsiLdGuard` to the
  release version at the first release with NGSI-LD.
- civitas-core-platform: the defaults in `config-adapter-application/.../application.properties`
  (`apisix.ngsild.history.enabled=false`, `ngsild.history.enabled=false`,
  `max-anonymous-subscriptions=100`, `ngsild.reconcile.interval=PT5M`) differ from D-e, Q17 and Q18.
  The Helm values set them, but the defaults should match.
- civitas-core-deployment: SASL/SCRAM for Scorpio when the platform Kafka gets it (ADR 043, Q10).
  Postponed 2026-10-21: part of civitas-core-deployment#333 (comment added there), no own work
  item.
- civitas-core-deployment: switch NGSI-LD on in the staging environment when #2543 to #2548 are
  merged, and UAT on a cluster (AC-2, egress, Linkerd).
- Q23 (option A, 2026-10-20): civitas-core-platform branch `feat/ngsild-release-images`.
  `scorpio/patches/0001-keep-jsonldContext-of-subscriptions.patch` and `patches/README.md`: four
  changes in `SubscriptionController` (create), `SubscriptionService` (create, PATCH, reload,
  sync) and `SubscriptionTools.getContextForNotification`, plus the plain unit test
  `CivitasJsonldContextTest` (5 tests). The `Dockerfile` applies the patches with `git apply`
  (fails when a patch does not fit) and runs `Civitas*Test`. The dev environment builds the same
  image (`dev-environment/ngsi-ld/docker-compose.yml`, image `civitas/scorpio:6.0.1-patch1`);
  `dev-environment/ngsi-ld/scorpio/Dockerfile` is removed (this also closes R-33). Checked locally
  with JDK 21 and Maven 3.9.9: the patch applies to the fresh source of commit `59675831`, the
  5 tests pass, the build of the Dockerfile (AllInOneRunner, Kafka profile) passes; the 5 tests
  fail against the unpatched source. **Not checked:** a Scorpio with PostgreSQL and Kafka (real
  notifications), the image build itself (no Docker). The deployment needs no change.
- V-4 (from Run 5 of #2542, checked 2026-10-20): met in `feat/397-scorpio-ngsild`. The deployment
  has three `/v1/*` routes to portal-backend: `portal-backend-internal` (no host, priority 1),
  `portal-backend` (`portal.`, 10) and `portal-backend-api` (`management.`, 10). Each has a deny
  route for `/v1/contexts/*` on the same host with priority 100 (deviation 6). A deny route
  without a host only, as V-4 recommends, is not enough: APISIX matches routes with a host first.
  The NetworkPolicy `portal-backend` (ingress from APISIX only) is already on `develop`. Template
  test: `_assert_contexts_denied_on_public_hosts` finds every public route that can send
  `/v1/contexts/*` to portal-backend and requires a deny route on its host with a higher priority.
  It runs with NGSI-LD off and on. Mutations "no deny route on `management.`" and "deny priority
  10" fail the check.
- Fixes of the verification of 2026-10-20 (section 13, #397), not committed:
  - F-1: new APISIX global rule `ngsild-require-guard`
    (`components/apisix/values/configuration/base-values.yaml.gotmpl`), always present. While the
    `ngsi-ld-guard` plugin is not loaded, it answers 503 to every path that contains `/ngsi-ld/`
    (normalized `ngx.var.uri`, any case). So the routes of released NGSI-LD Datasets fail closed
    when NGSI-LD is off, also when Scorpio stays installed. With the plugin loaded, the rule does
    nothing. README "Switch NGSI-LD off": set `scorpio.scorpio.enabled: false` first, so that
    Helmfile removes Scorpio, and remove the component later. Tests: the rule is in the render
    with NGSI-LD off, on and with `enabled: false`; the rendered Lua function, run locally with
    stubs (LuaJIT through `lupa`, not a project dependency): 503 for NGSI-LD paths without the
    guard, no effect with the guard or on other paths. **Not checked:** APISIX on a cluster.
  - F-5: APISIX, portal and config adapter use one switch: the component `scorpio` in the list
    and `scorpio.scorpio.enabled`. Test `test_ngsild_switched_off_with_the_enabled_value`: no
    Scorpio, no plugin, no NGSI-LD variables, the global rule present, the database stays (AC-45).
  - F-2: the tags of `scorpio` and `ngsi-ld-guard` are `v1.3.0`, like the other platform images,
    so that the release changes all platform tags together. The test requires the same version as
    the config adapter. Known limit: the platform releases up to `v1.3.0` do not contain the two
    images. With NGSI-LD on, the pods do not start until the release that brings them; for tests
    before that release, the Operator sets the tags of a pipeline build (README).
  - F-4: README "Database": the platform also generates `db-ngsild` for an external database. The
    Operator sets the password in it after the first deployment (`kubectl patch`, restart); the
    generator keeps existing values. The test checks that the Secret is generated and kept. The
    test value `secret.generate: false` is removed: no template reads it.
  - F-3: README "Network": targets on ports other than 80 and 443 need an egress policy of the
    Operator. The rule in portal and plugin is not changed (other work item, spec gap): see the
    follow-up below.
  - F-6: the texts of the plugin image (deployment `images.yaml`, README, init container comment;
    platform `apisix-plugins/ngsi-ld-guard/Dockerfile` and README) say that the init container
    runs `cp` from the image once.
  - Follow-up, proposal for `/refine-spec 2547`: one rule for the ports of notification targets
    in portal, plugin and egress policy, for example only 80 and 443 (the portal and the plugin
    reject other ports), or a Helm value with the ports for all three.
- Fixes of verification Run 2 (section 13, #397, Y-1 to Y-7), 2026-10-20, not committed:
  - Y-1, Y-6: two lines for the NGSI-LD paths of named APIs, both matching only
    `^/v1/datasets/[^/]+/[^/]+/ngsi-ld(/|;|$)` (any case), the position after the slug that the
    config adapter forwards (`PathRewrite`). An STA API with the slug `ngsi-ld` is not affected.
    1. NGSI-LD off: an nginx `location` in the server block of APISIX
       (`apisix.nginx.configurationSnippet.httpSrv`) answers 503 before APISIX routes the
       request. Global rules of the Operator cannot switch it off; nginx matches the decoded URI,
       `;` covers path parameters.
    2. Always: the global rule `ngsild-require-guard` now uses `serverless-post-function` (not
       the usual `serverless-pre-function` of Operator rules) and the normalized `ctx.var.uri`
       of the router. It covers a plugin that fails to load while NGSI-LD is on. README: the
       Operator must not use `serverless-post-function` in an own global rule (APISIX removes a
       plugin that is in two global rules from both); a test checks that no platform rule does.
  - Y-7: the test requires the exact logic of the rule (an inverted condition fails, checked by
    mutation) and runs one table of 11 paths against the patterns of the rule and of the nginx
    location. No new dependency: the patterns are PCRE, the test uses Python `re`.
  - Y-3: a plugin or route with `part: <component>.<part>` exists only while that part is
    enabled (configuration release of apisix; the component files are read before the values of
    the components, so they cannot test the value). The internal `@context` route and plugin use
    `part: scorpio.scorpio`. The networkpolicies component skips all policies of a component
    whose parts are all switched off, except its default-deny (checked by mutation). The default
    render has the same NetworkPolicies as before.
  - Y-2: accepted by the developer, the release creates the image versions.
  - Y-4: not changed, spec gap of #2547 (follow-up above).
  - Y-5: not changed. The secrets component writes every database password also into the
    PostgreSQL namespace; it cannot see `embedded: false` of the environment, because the
    environment values load after the defaults. Same for all components with an external
    database. Proposal for a work item: the secrets component skips the PostgreSQL namespace for
    databases with `embedded: false`.
  - **Not checked:** nginx and APISIX on a cluster (the location and the rule are checked as
    rendered text and patterns only).
- Fixes of verification Run 3 (section 13, #397, Z-1 to Z-3), 2026-10-21, not committed:
  - Z-1: README text corrected. The internal `@context` route stays in APISIX after a switch-off,
    because the configuration job only sends `PUT`. The README gives the Admin API `DELETE` of the
    route, the service and the plugin config. The job is not changed: deleting objects is the
    same gap for every component (missed edge case of Run 3, proposal for a work item).
  - Z-2: the pattern of the location and of the rule is now
    `^/v1(;[^/]*)?/datasets(;[^/]*)?/[^/]+/[^/]+/ngsi-ld(/|;|$)`, so path parameters on `/v1` and
    `/datasets` (`normalize_uri_like_servlet`) also match the location; new path case in the
    test, checked by mutation. README: an own `httpSrv` snippet replaces the location; copy the
    location into it. The warning about `serverless-post-function` stays.
  - Z-3: new test `test_network_policies_stay_when_some_parts_of_a_component_are_off`
    (`keycloak.configUserCreation.enabled: false`, same NetworkPolicies as the default). The
    mutation of Run 3 fails it.
  - Result: 15 of 15 tests pass, pre-commit passes (prettier skipped, no Node.js).

- Dev environment of civitas-core-platform: `dev-environment/ngsi-ld/docker-compose.yml` (one
  database `ngb`, Scorpio default tenant, history switch `NGSILD_HISTORY_ENABLED`, dev default on);
  `dev-environment/apisix` mounts `apisix-plugins/ngsi-ld-guard` with `extra_lua_path` and enables
  the plugin; start/stop scripts with `--no-ngsild`; README.
- Taken from `feat/ngsi-ld` with the start script: the Flyway target fix (stop before the first
  Java migration). It is needed to start the dev environment on a fresh database.

### civitas-core-platform#2542

- `config-adapter-api`: `NgsiLdSchema` (attribute types), new `NgsiLdIds` (ID rule C1, C2,
  relationship objects, subscription ID parsing), new `NgsiLdValueSchemas` (value schemas and
  required list).
- portal-backend: public `@context` endpoint (`NgsiLdContextController`, `NgsiLdContextService`),
  context links on named APIs.
- **Deviation from C4:** instead of one schema per payload form, the config adapter generates one
  JSON Schema per attribute **value** (draft-07 subset, because the APISIX validator is draft-07).
  The plugin normalizes normalized, concise and keyValues forms itself and validates the values.
  Smaller route configuration (Q8).

**Design 11.10 built (2026-10-19): D1, D2, D7, and AC-12 of #2544**

- portal-backend `NgsiLdContextService`: term IRIs and `@vocab` use the logical element URN + `#`
  (`CoreUrn.logicalUrn`), no API base URL (D2). Context links: `contextTypes` gives each (element,
  entity type) pair once (D5); each NGSI_LD named API links
  `<previewUrl>/ngsi-ld/v1/jsonldContexts/<element URN>`; no link while the API has no URL.
  `NgsiLdContextController`: internal endpoint, `Cache-Control: private`.
- config adapter (C3): `context_public_base` = `apisix.api.public.url` + `/v1/datasets/<id>`;
  `context_url` of each entity type in the internal form. The property
  `apisix.ngsild.context.public.base` is removed.
- guard plugin: `GET jsonldContexts/{urn}` is answered by the plugin for the URNs of the Dataset
  (document from the internal endpoint, `application/ld+json`, `Cache-Control: private`); other
  URNs 404; the collection and other methods stay 403 (AC-12). Accepted context URLs: core
  context, internal form, and the public form below any named API of the Dataset. Requests:
  only `@context` members, `jsonldContext` and the `Link` header are rewritten; no plain text
  replace over request bodies any more (**fixes R-7**).
- OPA: pattern `jsonld-context` for `GET jsonldContexts/{urn}` → READ, open data anonymous.
- dev environment: deny route `ngsi-ld-contexts-deny` for `/v1/contexts/*` (404, priority 10
  above `/v1/*`); `APISIX_NGSILD_CONTEXT_PUBLIC_BASE` removed; smoke test checks D1, D2, AC-3,
  AC-12 and D7.
- **Deviations:** (1) the links use `previewUrl` (`publicUrl` of the saga, fallback
  `civitas.api.base-url`) instead of `civitas.api.base-url`: it is the same base as
  `context_public_base`, so links and plugin agree. (2) The deny route uses
  `serverless-pre-function`, because `fault-injection` is not enabled in the dev APISIX; the Helm
  chart chooses its own built-in plugin (civitas-core-deployment#397). (3) Responses keep a plain
  replace of the internal context base by the public path of the route: it only hides the internal
  host and has no SSRF effect.
- **Found, not done:** the config adapter (`NgsiLdSinks.from(..., complete=true)`) still rejects two
  NGSI_LD sinks with the same entity type; with D5 the guard configuration must then list each
  type once. Belongs to #2543.
- Tests: Lua 116/116 (3 runs; 3 new), Rego 429/429, portal-backend 1299 (+1 new: no link without
  URL), config adapter all modules (APISIX 188). Smoke test not run (no dev environment on this
  machine). The Lua tests ran with LuaJIT and cjson of OpenResty 1.29.2.5 outside APISIX.

**Fixes after verification Run 5 (2026-10-20): V-2, V-3**

- V-2, D8: config-adapter-api `NgsiLdContextId` (`<element URN>:<entity type>`, parse and
  build). The APISIX adapter (`context_url`) and the NiFi sink (`Context URL`) use it.
  portal-backend `NgsiLdContextService.context(id)`: terms for the entity type and the attributes,
  no `@vocab`, no term for the model title; an ID without a valid URN and a valid type → 404.
  Links: `<previewUrl>/ngsi-ld/v1/jsonldContexts/<element URN>:<entity type>`; a sink without an
  entity type gets no link. Guard plugin: the index `context_ids` and `rules.context_of(idx, id)`
  (used by `serve_context`); the plugin does not parse the ID, it only compares it with its
  configuration.
- V-3: Lua test "GET jsonldContexts/{id}: only a context of an entity type of the dataset" (own,
  foreign, unknown, URN alone, other type, other version, other Dataset); Rego test
  `test_anonymous_not_open_ngsi_ld_context_denied` (401). Smoke test: the type term, no own
  `@vocab`, 404 for the URN alone.
- Tests: Lua 117/117, Rego 430/430, portal-backend 1301/1301, config adapter api, apisix and
  nifi (`mvn install -DskipITs`) BUILD SUCCESS. Smoke test not run (no dev environment).
- Deployment: no change; the context base URL stays, only the path after it changes.

**Fixes after verification Run 6 (2026-10-20): W-3, W-4**

- W-4, D9: config-adapter-api `NgsiLdCoreTerms` (the term list of the core context v1.9 as a
  resource file `ngsi-ld-core-terms-v1.9.txt`, loaded 2026-10-20, and the member names of
  NGSI-LD). `NgsiLdSchema.attributeTypes` rejects a member name as an attribute (the release of
  the NGSI-LD Data storage fails with a clear message). `NgsiLdSinks` and portal-backend
  `DataSinkService` reject a core term as `entityType` (400). `NgsiLdContextService` gives core
  terms no own term. Not built: an early check of the attribute names when the Data storage is
  saved in the portal (the release check is the first one); the frontend shows the 400 message
  of the backend.
- W-3: the old context ID (without `:<entity type>`) is corrected in the texts: dev README,
  Rego comment and `data.json` comment (main session); `NgsiLdGuardConfig`, the README of
  config-adapter-apisix, the OpenAPI example of `NamedApiOutputDTO` and a frontend test fixture
  (sub-agents of R-43).
- W-5 (`NgsiLdContextId.of` does not check its parts) is not fixed: not requested; no security
  effect.

**Fixes after verification Run 7 (2026-10-21): X-5, X-6, X-7, W-5**

- X-5: the D9 text and the Javadoc of `NgsiLdContextService` and `NgsiLdCoreTerms` no longer
  give `name` as a core term (`name` is not in the core context v1.9 and gets an own term).
- X-6 (decision of the developer, fail closed, recorded in D9): `NgsiLdCoreTerms.isNotInBrokerCore`
  lists the six terms of the core context v1.9 that the core context of Scorpio 6.0.1 does not
  define (compared with `V20250913.1__corecontext19.sql` of commit `59675831`).
  `NgsiLdSchema.attributeTypes` rejects them as attribute names (release fails with a clear
  message). Entity types: unchanged (all core terms are already rejected).
- X-7: smoke test: a Draft version through the named API → 404 (AC-4); `GET /jsonldContexts` with
  a login → 403 (AC-12); the context has no own term for `status` and `location` (D9); a Data
  storage with the core term `Feature` as entity type → 400 at the portal (D9); section 5b: a
  Data structure with the attribute `observedAt` → the release does not reach AVAILABLE (D9).
- W-5: `NgsiLdContextId` checks its parts in its constructor (valid element URN, entity type
  pattern), so `of` throws `IllegalArgumentException`. Test fixtures with invented URNs
  (config-adapter-apisix `ApisixSagaHandlerTest`, portal-backend `DataSetAssemblerTest`) now use
  a valid CORE URN.
- Tests (2026-10-21, after a restart of the machine with a new Maven repository): config
  adapter all modules BUILD SUCCESS (api 675, APISIX 189, NiFi 574, ngsild 70, others as before);
  portal-model 63; portal-backend 1317/1317 (with `-Dmodel-forge.version=0.1.0`, the Model Forge
  of this tree: the SNAPSHOT in the registry is built from `develop` and already has the HTTP
  connector, so `ConnectorJsonTest` fails against it); Lua 120/120; OPA 430/430. Not run:
  frontend (only a comment in a generated file changed), authz-repository (no change),
  integration tests and smoke test (no Docker).

### civitas-core-platform#2543

- portal-model: `DataSinkType.NGSI_LD`, `ApiStandard.NGSI_LD`.
- portal-backend: NGSI-LD sink configuration with allowlist; one NGSI_LD sink per entity type and
  Dataset; a Dataset with an NGSI-LD API can be staged without a Pipeline.
- **Added (AC-1):** feature switch `civitas.ngsild.enabled` (env `CIVITAS_NGSILD_ENABLED`, default
  false). When off, new NGSI-LD Data storages and named APIs are rejected with 400; the frontend
  hides them. The frontend reads the switch from a new field `features.ngsiLd` of `GET /users/me`,
  because the portal had no runtime settings endpoint.
- portal-frontend: NGSI-LD storage node and panel, allowlist field, NGSI-LD API page.
- NiFi: `PutNgsiLdEntity` with property `Dataset ID` (lower-case UUID), no tenant header, ID rule
  for entity IDs and Relationship objects. A Relationship value that is not an ID (array, object)
  goes to `failure`; an ID of another Dataset is moved into the own Dataset.
- config-adapter-nifi: NGSI-LD sink stage and fragment.
- config-adapter-ngsild: PROVISION (reachability check).

**Open todos built (2026-10-22): D5, D6, R-8 to R-11, R-15 to R-17, R-24 to R-28, R-32, R-34, R-39, R-47, R-48**

- portal-backend: `DataSinkService.validateUniqueNgsiLdEntityType` is removed (D5, R-30 dropped).
  New `validateOneVersionPerNgsiLdEntityType`: an NGSI_LD Data storage with an entity type that
  another NGSI_LD Data storage of the Dataset has, but with another `element`, gives 409
  `UNIQUE_CONSTRAINT_VIOLATION` (D6). New `NgsiLdSinkReleaseValidator`, called in
  `DataSetService.release`: each NGSI_LD Data storage must pin exactly an AVAILABLE Data structure
  version (R-8; also for a Dataset without a Pipeline), and D6 is checked again.
- portal-model: `DataSink.pipelines` has `@BatchSize(100)` (R-28).
- config adapter: `NgsiLdSinks.from(..., complete=true)` merges Data storages of one type and one
  version into one entry. Another version of one type is rejected (D6, fail closed).
  `NgsiLdSchema` treats `@context` as an entity member (R-10). `NifiSagaHandler`: `Required
  Attributes` is left out also when several Pipelines write into several NGSI_LD Data storages of
  one entity type. `put_ngsi_ld_entity.json` has no framework retry (R-17). R-34 texts corrected
  (`DEPLOYMENT.md`, `application.properties`, `NgsiLdPlatformConfig`, config-adapter-nifi README).
- NiFi `PutNgsiLdEntity`, `EntityMapper`:
  - Input forms (R-47, AC-58, R-10, R-39): flat records and ready entities (normalized, concise,
    instance lists), detected for each attribute with the rules of `normalize_attribute`.
  - Entity checks: `type` must be the Entity Type. `@context` must be the Context URL, the core
    context v1.9, or the public URL of the own context.
  - Attribute checks: keys must be compact, as `check_keys`. Members of an attribute other than
    `observedAt`, `unitCode`, `datasetId` and `lang` are rejected (closed world; the API has the
    same rule since R-22, shared vectors `t/attribute-cases.json`). An own `observedAt` must be a
    date-time and is kept (D4).
  - IDs: entity IDs and Relationship objects with `/ ? # % [ ]` are rejected (R-26).
  - Transport and error handling: the properties are parsed in `@OnScheduled`; the answer is read
    up to 1 MiB (R-27). Records with the same entity ID go in several requests, in their order
    (R-11). In a 207, an entity that the answer does not name goes to retry; this covers an empty
    or a non-JSON body (R-9). A transient error of one entity goes to retry (R-25). Only 400, 413
    and 422 go to failure; every other 4xx goes to retry (R-24).
- portal-frontend: D5, D6: the editor allows one entity type in several nodes with the same
  version; another version is a validation error (`ngsiLdEntityTypeVersionConflict`), and the 409
  shows its own toast. R-15: a shared Data storage is deleted at most one time for each Save All.
  R-16: a node whose update was skipped gets the `configurationUrn` of the update that ran. R-32:
  the NGSI-LD panel shows a message for a duplicate allowlist entry (host compared without case)
  and links its errors with `aria-describedby` and `aria-invalid`; the Format label in
  `AttributeManager` has `htmlFor`.
- R-48: checked with the existing tests (element change without confirmation, type change only
  with `confirmDataLoss`, PRUNE by type) and the release check (a new AVAILABLE version passes).
- R-36: the repository has no place for release notes. Text for the release notes: (1) API:
  `DataSinkOutputDTO.pipelineId` is now `pipelineIds`, a list (AC-46). (2) Deleting a Data storage
  that a Pipeline still writes into returns 409 for all Data storage types. (3) PostGIS: a Mapping
  outputs only its target fields; an unmapped source field with the name of a column is no longer
  written; a Pipeline that filled an UPSERT key column only that way sends its records to the
  error sink after the upgrade (H-12).
- **Deviations:** (1) The writer count for `Required Attributes` counts the Pipelines of all
  NGSI_LD Data storages of one entity type (with D5 they write into the same entities, as AC-46).
  (2) The sink accepts the public context URL with any http(s) origin, because NiFi does not know
  the API base; the Dataset, the slug shape and the context ID are checked, and the sink always
  writes the internal Context URL. (3) The input form is detected for each attribute; there is no
  property for it. A flat object value with a member `value`, `object`, `languageMap` or an
  NGSI-LD `type` is read as concise form, as the API does without `options=keyValues`.
- **Follow-ups:** moving all NGSI_LD Data storages of one entity type to a new version (D6 checks
  each save by itself; candidate for `/refine-spec`); labels without `htmlFor` in
  `AttributeManager` (Name, Type, Cardinality, CRS, Default value; small accessibility work item).
- Tests (2026-10-22): config adapter all modules BUILD SUCCESS (api 677, NiFi 577, APISIX 189,
  ngsild 70); NiFi processors 97; portal-model 63; portal-backend 1327; frontend vitest 1420
  passed, eslint 0 errors, tsc no new errors. Not run: integration tests and smoke test.

### civitas-core-platform#2544

**D10 built (2026-10-22): the plugin is the PEP, OPA decides (11.0, contract C11).** The notes
after this block describe the plugin before D10; where they name a decision of the plugin, OPA
makes it now.

- authz: new package `civitas.ngsild` (`authz/rego/policy/ngsild.rego`), decision
  `civitas/ngsild/decision`. It decides the rules of 11.4 from the facts and the route
  configuration: Dataset in the path, Link context, `joinLevel`, the history switch and the
  read-only Temporal API, subscription access (anonymous, owner, manager), "Enable subscriptions",
  "Enable data writes" (#2545), the ID in the path, the context ID, type and attribute names, the
  IDs and the literal start of `idPattern`, body contexts, `jsonldContext`, the entity facts (ID,
  types, type part of the ID, attributes, contexts; for a batch per entry), the ID of a new
  subscription, the notification target (URL, forbidden hosts, allowlist, resolved addresses), the
  lifetime of anonymous subscriptions (`max_expires_at`), and in a second call the IDs of a
  response (`allowed_ids`) and the visible subscriptions of a broker page
  (`visible_subscriptions`). The violation with the lowest order wins; the orders give the status
  codes of the plugin before D10. A missing fact fails closed.
- The manager Permission (`DATASET_SUBSCRIPTION_MANAGE`) is evaluated in `civitas.ngsild`: on the
  Tenant, unscoped, on the Dataset or on its Data pool. The pseudo endpoint
  `subscription-management` is removed from the mapping and the provider.
- `mask.rego` masks `/input/ngsild/request/subscription` and `/input/ngsild/response/subscription_ids`
  (the owner part of subscription IDs, section 7).
- The shared target vectors `t/target-cases.json` are read by the Rego tests too
  (`authz/rego/test/vectors/target_cases/data.json` is a symlink to the file).
- Plugin `rules.lua`: the functions parse, check the form and the values, return the facts and
  apply the decision (`split_ids`, `parse_id_pattern`, `wrap_id_pattern`, `context_urls`,
  `contexts_mappable`, `parse_link_header`, `validate_entity` and `validate_attribute_fragment`
  with facts, `batch_facts`/`batch_apply`, `selector_facts`/`apply_selectors`,
  `query_body_facts`/`apply_query_body`, `prepare_subscription`/`finish_subscription`,
  `response_ids`, `own_predicate`, `keep_subscriptions`, `target_needs_lookup`). The response
  filters take the predicate of the decision instead of the Dataset prefix. Removed decisions:
  `check_ids`, `check_id_pattern`, `check_context_value`, `check_link_header`,
  `subscription_access`, `filter_subscriptions`, `check_resolved_target`, `address_is_blocked`,
  `valid_owner`.
- Plugin `ngsi-ld-guard.lua`: `decide` and `authorize`. The plugin answers with the status and the
  reason of OPA, and with 503 when OPA cannot be asked or sends no decision. Only `X-Userinfo`
  goes to OPA, the path without the query, and the configuration without the broker URL, the OPA
  settings and the value schemas. `opa_url` is required; `opa_policy` default
  `civitas/ngsild/decision`. The plugin logs no denials, only technical errors (R-21). It resolves
  a notification host only when the target can pass; the addresses go to OPA.
- R-14: `/attributes?details=true` with more than `max_count_queries` (default 100) count queries
  → 400.
- config-adapter-apisix: `apisix.ngsild.opa.policy` default `civitas/ngsild/decision`
  (`NgsiLdGuardSettings`, `application.properties`, `DEPLOYMENT.md`, README).
- **Deviations from the design:**
  - (1) The decision also has `status` (C11 names `allow` and `reason`), so that the plugin keeps
    the status codes (400, 403, 404, 405, 503).
  - (2) The plugin checks the form of the request before it asks OPA. A request with a form error
    and a denied rule now gets the form error (400), for example an invalid body with "Enable
    subscriptions" off. Before D10 some rules came first.
  - (3) The literal start of an `idPattern` stops before a character with a quantifier (`x*`,
    `x?`, `x+`, `x{…}`): `^urn:ngsi-ld:<ds>:?…` is now rejected (before: wrapped as `(?:?…)`).
  - (4) Form texts: a create without ID gives "the entity ID is missing"; a batch delete entry that
    is not a string gives "a batch delete needs a list of entity IDs".
  - (5) The plugin keeps the allowlist match only to decide whether it resolves a host name (no
    DNS lookup for a target that OPA rejects). OPA checks the allowlist again.
  - (6) R-23: the CI job of the plugin tests is in the branch `feat/ngsild-release-images` (Q22);
    the Rego tests run in the existing job `test-authz-rego`.
- Tests (2026-10-22): see the test summary at the end of the #2547 block of this run.
- APISIX plugin `apisix-plugins/ngsi-ld-guard` (Lua, rules module, 75 unit tests in the APISIX
  image, README).
- config-adapter-apisix: NGSI_LD route to Scorpio, only `NGSILD-Tenant` removed, guard
  configuration C3 written on create and update, restored on RESTORE_ROUTE.
- authz: NGSI-LD path mapping from `feat/ngsi-ld`; `notifications` has no mapping (denied);
  deleting an attribute needs `DATASET_PAYLOAD_DELETE` (section 6).
- **Deviations, stricter than 11.4:** `%` and `\` in the decoded path, repeated boundary
  parameters, `notification.join` and the query parameter `entityMap` are rejected; `idPattern` is
  capped at 256 characters and allows only escapes with the same meaning in Java and POSIX;
  non-context `Link` values are dropped; top-level entities of other Datasets are always removed
  from a response, not only with `join=flat`.
- **Status codes:** NGSI-LD 1.9 has no error type for 403; the plugin uses `OperationNotSupported`.
  Wrong method on a known path: 405. Body too large: 413.
- `/types`, `/attributes`: short names as `id`; `attributeCount` from one count query per type and
  attribute.

**Context backend built (2026-10-22): design 11.11, D11 to D16**

- portal-backend, portal-model: the payloads of `DATASET_CREATE` and `DATASET_UPDATE` carry
  `context` (the finished `@context` document from `NgsiLdContextService`) on each `NGSI_LD`
  sink (`DataSinkPayload`, `DataSetSagaPublisher`). The publish fails before Kafka when the
  document cannot be built. `NgsiLdContextController` and the permit path `/contexts/**` are
  removed (C10); `GET /v1/contexts/{id}` gives 401 without a token and 404 with one.
- config-adapter-api: `NgsiLdSinks.Sink` carries `context` (required for a complete payload);
  new `NgsiLdContextUrls` builds `<read base>/<datasetId>/<contextId>` for the APISIX guard
  (C3), the NiFi sink stage, `ScorpioClient` and the store client.
- config-adapter-ngsild: `ContextStoreClient` (WebDAV over OkHttp: PUT, DELETE with
  `Depth: infinity`, JSON listing) and `ContextReconciler`. PROVISION writes the folder,
  PAUSE and UNPROVISION delete it; RECONCILE deletes folders of Datasets that are unknown or
  not `AVAILABLE`. Settings `ngsild.context.store.url`, `.username`, `.password` (required; the
  password is not in `toString`, logs or saga errors).
- config-adapter-flowable: `dataset-create.bpmn` runs PROVISION and PRUNE before CREATE_ROUTE
  (D13). A failed PROVISION, PRUNE or CREATE_ROUTE deletes the folder and creates no route; a
  later failure deletes the route, then the folder.
- Guard plugin: `serve_context` answers 502 and logs an error when the backend has no document
  for an ID of C3 (D14). The URL mapping needed no change: it works relative to
  `context_internal_base`.
- dev-environment: service `civitas-ngsild-contexts` (`nginxinc/nginx-unprivileged:1.30.6`,
  pinned by digest, read-only root, `cap_drop ALL`), configuration in
  `ngsi-ld/context-backend/` (`nginx.conf`, dev-only `htpasswd`), volume
  `ngsild_contexts_volume`, ports 127.0.0.1:9095 (read) and 9096 (write). The context bases of
  the adapters point to the read listener. `smoke-test.sh` checks the folder after release,
  unrelease and delete, 405 and 401 on the listeners, and D14 (502).
- NGINX checked in a single container: write listener 401 without or with wrong credentials,
  PUT 201/204, listing, DELETE of a folder only with `Depth: infinity`, body limit 1 MB (413);
  read listener GET and HEAD with `application/ld+json`, all other methods 405, no listing,
  `../` 400.
- **Deviations from 11.11:**
  - (1) C13 carries only the document, no context ID: the adapter builds the ID from
    `element` and `entityType`. The delete payload carries no document (the delete removes
    the folder; a missing model must not block a delete).
  - (2) PROVISION deletes the folder first and then writes all documents, so the folder holds
    exactly the documents of this release and a retry gives the same result.
  - (3) RECONCILE keeps a folder when the Dataset state has no status (deleting the folder of a
    released Dataset breaks its writes); it ignores names that are not UUIDs.
  - (4) The adapters reject a Dataset ID that is not a UUID when they build a context URL
    (CREATE_ROUTE, NiFi sink).
  - (5) The default `apisix.ngsild.context.internal.base` (portal-backend) is removed from
    `application.properties`; Helm and the dev environment set all three bases.
  - (6) On the write listener a method that is not allowed gets 405 before the Basic Auth check.
  - (7) dev-environment: a one-shot `ngsild-contexts-init` container sets the owner of the new
    volume (in Kubernetes `fsGroup` does it).
- **Not done:** the Testcontainers integration test of the store client against NGINX (11.11
  test approach; covered by MockWebServer unit tests and the smoke test); the diagram layout of
  `dataset-create.bpmn` still shows the old order (the wiring is correct; tidy it in a modeler).
- **civitas-core-deployment (MR !378) needs:** component `context-backend` (NGINX image and
  `nginx.conf` as in `dev-environment/ngsi-ld/context-backend/`, one replica, strategy
  `Recreate`, PVC ReadWriteOnce, `fsGroup`, emptyDir for `/tmp`, generated Secret and htpasswd);
  NetworkPolicies (read 8080 from APISIX, Scorpio, NiFi; write 8081 from the config adapter;
  Scorpio egress to 8080 instead of APISIX:9080); values `APISIX_NGSILD_CONTEXT_INTERNAL_BASE`,
  `NIFI_NGSILD_CONTEXT_INTERNAL_BASE` to the read listener and `NGSILD_CONTEXT_STORE_URL`,
  `_USERNAME`, `_PASSWORD`; remove the route `ngsild-contexts-internal` and its plugin
  configuration; `APISIX_NGSILD_OPA_POLICY` to `civitas/ngsild/decision`.
- Tests (2026-10-22): Lua 140/140 (local and APISIX image); portal-backend 1358 unit tests,
  integration tests `SecurityPermitPaths`, `DataSetSagaPublisher`, `OpenApiSpec`,
  `PipelineController`, `DataSetController` (251); config-adapter `verify -DskipITs`: api 692,
  apisix 195, flowable 169, nifi 579, ngsild 99, application 33.
- Smoke test (`dev-environment/ngsi-ld/smoke-test.sh`, 2026-10-22, unpatched Scorpio image
  `civitas/scorpio-aio-kafka:6.0.1`): 100 checks pass, among them all of 5a (context backend,
  D11, D14) and the folder of P removed after unrelease and back after release. The
  subscription checks of 8, 8b, 8c and 11 fail with 503 or follow from it: the unpatched
  Scorpio loads the public `jsonldContext` (Q23); the script stops in 11b. Section 12 checked
  by hand: no folder after unrelease and delete, store empty. Fixed in the script: section 7
  wrote the W entity with the @context of P; the plugin rejects it correctly (D1), so W now
  uses its own @context. To do: run again with the patched image (branch
  `feat/ngsild-release-images`).

**Fixes after Run 9 (2026-10-22): K-1, D17 (K-2), K-3, K-4, K-5**

- K-1: `dataset-unrelease.bpmn` chooses the operation of the NGSI-LD step by an expression:
  `PAUSE` when no earlier step failed, else the new `PAUSE_SUBSCRIPTIONS`. `NgsiLdSagaHandler`
  pauses the subscriptions with both and deletes the folder only with `PAUSE`; it logs a
  warning when it keeps the folder. The failure is still reported (`publish-failure`).
  `dataset-delete.bpmn` is not changed: portal-backend deletes no AVAILABLE Dataset, so a failed
  delete leaves no released Dataset. Tests: `NgsiLdBpmnTest` (route or Pipeline delete failed →
  folder kept, failure reported; normal path → `PAUSE`), `NgsiLdSagaHandlerTest`.
- D17: `ngsild.context.reconcile.grace` (`NgsiLdSettings`, default `PT5M`; invalid or negative
  stops the handler at start). `ContextStoreClient.folders()` returns the name and the
  modification time of the listing (RFC 1123). `ContextReconciler` keeps a folder that is
  younger than the grace period or has no time, without an authz lookup. Docs:
  `config-adapter/DEPLOYMENT.md`, `application.properties`, `config-adapter-flowable/README.md`,
  `dev-environment/apps/docker-compose.yml` (the default value).
- K-3: the plugin answers a 502 of `serve_context` with the title "@context not available"
  (`test_handlers.lua`).
- K-4: `ContextStoreClientIT` (Testcontainers, image of D15 in `TestContainerImages`): PUT and
  read, listing with times, DELETE with `Depth: infinity`, 401 without and with wrong
  credentials. It uses `nginx.conf` and `htpasswd` of `dev-environment/ngsi-ld/context-backend/`
  directly, so the test and the dev environment cannot differ.
- K-5: the diagram of `dataset-create.bpmn` shows the order of D13; the process part is not
  changed.
- Deviations: (8) the new operation `PAUSE_SUBSCRIPTIONS` (11.11 has only `PAUSE`); the delegate
  removes `sagaError` from the payload, so the handler cannot see the failure itself. (9) A grace
  period of `PT0S` is allowed and turns it off. (10) The regex in `renovate.json` also matches a
  value with `@sha256:` and a constant that wraps after `=`; all constants still match. (11) New
  test-scoped dependencies of `config-adapter-ngsild`, all managed in the parent pom:
  `config-adapter-api` test-jar, `testcontainers`, `testcontainers-junit-jupiter`.
- civitas-core-deployment MR !378: optional value `NGSILD_CONTEXT_RECONCILE_GRACE`; the write
  listener must keep `autoindex_format json` (D17 reads `mtime`). The NetworkPolicy test of the
  write listener is still open there.
- Tests: Lua 140/140; config-adapter `verify -DskipITs`: api 692, apisix 195, flowable 170,
  nifi 579, ngsild 111, application 33, with spotless, PMD, CPD, SpotBugs; `ContextStoreClientIT`
  5/5 (through a temporary local Docker socket forwarder, stopped).

### civitas-core-platform#2545

- Plugin: prefix on every ID, own `@context` only, compact keys only, type and value validation,
  batch results (207; all invalid → 207 without a broker call; empty batch → 400; `upsert` with
  `options=update` skips the required check).
- Numbers re-encoded by the plugin keep 16 significant digits (cjson limit).

**Built (2026-10-22): R-37, R-22, R-39, R-41; the write switch in OPA (D10)**

- authz: `PUT /entities/{id}` needs only `DATASET_PAYLOAD_UPDATE` (R-37; `data.json`, coverage
  test, new test: UPDATE alone allowed, CREATE alone denied). Upsert still needs both.
- OPA: "Enable data writes" (`writes_enabled`): every write (create, replace, merge, append and
  update of attributes, PATCH and PUT of one attribute, delete of an entity or an attribute,
  batch) → 403 "data writes are not enabled for this API" when the switch is off or missing;
  reads stay (AC-50). Plugin schema key `writes_enabled`, default false.
- R-22: the plugin checks the members of an attribute in normalized or concise form: besides the
  type and the value only `observedAt` (a date-time), `unitCode`, `datasetId` and `lang`
  (strings), and `instanceId` in a partial write. A sub-attribute or a system member → 400. This is
  the rule of the Pipeline sink (#2543).
- R-39: shared test vectors `t/attribute-cases.json` (16 cases), read by the plugin test
  (`test_attribute_cases.lua`) and the sink test (`AttributeCasesTest`): both write paths give the
  same result.
- R-41 (AC-50, AC-51; N1), "Enable data writes":
  - Data: `named_apis.writes_enabled`, boolean, not null, default false (migration
    `V1_2_30__named_api_writes_enabled.sql`; existing named APIs are off). portal-model
    `NamedApi.writesEnabled`.
  - portal-backend: input DTO optional (absent → false), output always. `true` on a named API that
    is not NGSI_LD → 400 (`INVALID_INPUT`). It changes under the existing rules for named APIs
    (only in DRAFT). The saga payload has `namedApis[].writesEnabled` on every entry.
  - portal-frontend: switch "Enable data writes" / "Datenschreibzugriffe aktivieren" with help
    text on the NGSI-LD API page, next to "Enable subscriptions"; off by default, read-only in
    view mode. The API card (release preview) shows "Data writes: On/Off".
  - Config adapter: `NamedApi` record with `writesEnabled`. APISIX adapter: guard key
    `writes_enabled` on every NGSI_LD route, from the flag of its named API, also on UPDATE_ROUTE;
    RESTORE_ROUTE puts back the old value. `NgsiLdGuardConfig.forRoute` takes the payload and the
    slug.
  - No lifecycle behaviour (no PAUSE, no RECONCILE).
  - Smoke test: P and W with the switch on; Dataset M without the field shows the switch off
    (AC-50); in 11c, with the switch off on P, POST `/entities`, batch upsert and PATCH `/attrs`
    give 403, no entity is stored, and the read stays 200.
- Tests (2026-10-22): see the test summary at the end of the #2547 block of this run.

### civitas-core-platform#2546

- Plugin: `/temporal/**` GET only, prefix rules, 503 when the history is off.
- Scorpio `SCORPIO_HISTORY_AUTORECORDING` and config adapter `APISIX_NGSILD_HISTORY_ENABLED` must
  have the same value.

**Built (2026-10-22): R-42; the history rules in OPA (D10)**

- D-e: the history is on by default. Plugin `history_enabled` default true. Config adapter:
  `apisix.ngsild.history.enabled` and `ngsild.history.enabled` default true (blank → true;
  `application.properties`, `NgsiLdGuardSettings`, `NgsiLdSettings`, `DEPLOYMENT.md`, READMEs).
  The Helm values of civitas-core-deployment#397 have the history on already (C7).
- The rules "history off → 503" and "the Temporal API is read-only → 405" are decided by OPA
  (Rego `test_temporal_*`); the plugin test checks that the plugin keeps the status of OPA.
- Not done: AC-23 end to end (the dev environment runs with the history on). Release notes text:
  "The NGSI-LD history (Temporal API) is on by default; set `ngsild.history.enabled: false` in Helm
  to switch it off."

### civitas-core-platform#2547

- Plugin: subscription ID with Dataset and owner, owner check, manager check as a second OPA
  decision, allowlist and private-range check, anonymous expiry cap, filtered list with own
  pagination, marker `X-Civitas-Paused-By-Platform` (receiverInfo) removed from responses and rejected in requests.
- portal-model: `DATASET_SUBSCRIPTION_MANAGE`, Roles Data Steward and Data Owner.
- portal-backend and frontend: allowlist validation rejects internal hosts (localhost,
  `*.localhost`, `*.svc`, `*.cluster.local`, single-label names, private and reserved IP ranges in
  all notations). AC-30 was reworded accordingly.

**R-46 (2026-10-20): no limit on the number of anonymous subscriptions (Q18, AC-44)**

- Why: Q18 removed the limit of 100 for each Dataset (E9), but the plugin still counted the live
  anonymous subscriptions of the Dataset (a scan of the broker list) under a lock per Dataset in
  the shared dict `ngsi-ld-guard-locks`. The deployment (#397) does not declare that dict, so every
  anonymous create got 503 (fail closed).
- Plugin: `max_anonymous_subscriptions` (schema), `below_anonymous_limit`,
  `lock_anonymous_create`, `unlock`, the `log` phase, `require("resty.lock")` and
  `rules.count_anonymous_subscriptions` removed. An anonymous create is checked as before
  (ID with owner `anonymous`, `expiresAt` capped by `anonymous_max_lifetime_seconds`, allowlist,
  target resolution) and then forwarded. The plugin needs no shared dict; its caches are per
  worker (`resty.lrucache`).
- Config adapter: the setting `apisix.ngsild.max-anonymous-subscriptions` and the guard key
  `max_anonymous_subscriptions` removed (`NgsiLdGuardSettings`, `NgsiLdGuardConfig`,
  `application.properties`, `DEPLOYMENT.md`, README). The test asserts that the key is not sent.
- Dev environment: `APISIX_NGSILD_MAX_ANONYMOUS_SUBSCRIPTIONS` removed; smoke test 8b now creates
  four more anonymous subscriptions on P and expects 201 for each (AC-44).
- Still in place: the 1 h lifetime and rate limiting by the Operator (APISIX global rule,
  README). *Correction 2026-10-20 (Run 6, W-1): "Enable subscriptions" (AC-55) did not exist yet
  when R-46 was built; it is built with R-43, see below.* The broker list is still read for the filtered
  list of the manager and the owner (no change).
- Deployment: no change needed; the #397 branch sets neither the limit nor the shared dict
  (checked 2026-10-20).
- Tests: Lua 116/116 (the count test removed), config adapter api, apisix, application and
  their dependencies BUILD SUCCESS (APISIX 187). Smoke test not run (no dev environment).

**Q23, plugin side (2026-10-20): one context URL in both directions (V-1, option A)**

- Needs the patched Scorpio (Decision log, Q23 option A). The unpatched Scorpio loads the public
  `jsonldContext` and gets 401, so the plugin and the patch go together.
- `rules.subscription_context` chooses one context, in this order: the client `jsonldContext`;
  the one entity type context of the request (body `@context` or `Link`); on create, the type
  when the entity selectors name exactly one type of the Dataset; on PATCH, the stored
  `jsonldContext` (the plugin reads the subscription first); else the core context. A request
  context that differs from `jsonldContext` → 400; two entity type contexts in one request →
  400 (a subscription has one `jsonldContext`). Every entity selector (of the body, else of the
  stored subscription) must name the type of that context, else 400: an entity type is a term
  only in its own context (D8), so with another context the broker would expand it into another
  IRI and the subscription would never match. Thus one subscription covers one entity type; a
  create without `entities` on a Dataset with several types gets 400.
- To the broker: body `jsonldContext` = the public URL (the client string when it is the public
  form, else `<context_public_base>/<slug of the request>/ngsi-ld/v1/jsonldContexts/<context
  ID>`), no body `@context`, `Link` = the internal URL of the same document (none for the core
  context), `Content-Type: application/json`. Thus Scorpio does not add `?type=implicitlyCreated`
  to a body context on PATCH, and every PATCH sends the matching context again (the broker
  replaces the stored compaction context on each PATCH).
- `prepare_subscription` no longer rewrites `jsonldContext` to the internal URL. The access
  phase keeps the internal URL of the `Link` header (`link_url`).
- Tests: Lua "context of a subscription: one document for request and notification (Q23)" (own,
  other slug, internal form, mismatches, two types, selector default, PATCH with stored value,
  old broker URL → core, core context). Smoke test section 8: the notification shows the public
  URL of the client and no internal or broker URL; `GET /subscriptions/{id}` returns it.
- Edge cases (candidates for `/refine-spec`): one subscription for each entity type (above;
  before, a subscription on several types was accepted but could not match after D8); a client
  that sends `application/ld+json` gets its context moved to the `Link` header; a PATCH always
  reads the stored subscription first (one more broker call).

**W-2 (Run 6, 2026-10-20):** the dev APISIX configuration no longer declares the shared dict.

**R-43 (2026-10-20): "Enable subscriptions" (AC-55, AC-56; W-1 of Run 6)**

- Data: `named_apis.subscriptions_enabled`, boolean, not null, default false (migration
  `V1_2_29__named_api_subscriptions_enabled.sql`; existing named APIs are off). portal-model
  `NamedApi.subscriptionsEnabled`.
- portal-backend: input DTO optional (absent → false), output always. `true` on a named API that
  is not NGSI_LD → 400 (`INVALID_INPUT`). It changes under the existing rules for named APIs
  (only in DRAFT; a released Dataset is unreleased, edited and released again, the AC-56 flow).
  The saga payload has `namedApis[].subscriptionsEnabled` on every entry, through the new
  `NamedApiPayload` of portal-model (same pattern as `LayerPayload`).
- authz-repository: the dataset-pool response (`ngsild.portal.dataset-state.url`) has
  `subscriptionsEnabled` = at least one NGSI_LD named API of the Dataset has the switch on (one
  query, `findWithNamedApisById`).
- portal-frontend: switch "Enable subscriptions" / "Abonnements aktivieren" with help text on
  the NGSI-LD API page, off by default, read-only in view mode; the API card shows
  "Subscriptions: On/Off"; hidden for other standards and when `features.ngsiLd` is off. **Fixed
  on the way:** the frontend sends all named APIs in each PATCH and rebuilt the other APIs without
  the flag; `toNamedApiPayload` keeps it.
- config adapter: `NamedApi` record of config-adapter-api with `subscriptionsEnabled` (absent or
  not `true` → false). APISIX adapter: guard key `subscriptions_enabled` on every NGSI_LD route,
  the flag of its named API; also on UPDATE_ROUTE without NGSI_LD sinks (deviation: otherwise a
  switch-off could not reach the route); RESTORE_ROUTE puts back the old value.
- NGSI-LD adapter: PROVISION (release) pauses every active subscription of the Dataset with the
  platform marker when no NGSI_LD named API has the switch on (a failure of one subscription
  fails the step at the end, the others are still paused; the compensation does not resume).
  RECONCILE: switch off → pause, never resume; resume of a platform-paused subscription only when
  released, switch on, not expired and the owner has READ. Anonymous rules unchanged. An
  authz-repository without the field gives false (secure default): deploy both together.
- Guard plugin: `subscriptions_enabled` (default false); off → `POST /subscriptions` and
  `PATCH /subscriptions/{id}` 403; read and delete stay possible.
- The switch is per named API, the subscriptions are per Dataset: with two NGSI-LD APIs, the
  subscriptions of the Dataset stay active while one API has the switch on.
- Smoke test: P with the switch on, W off; logged-in subscription on W → 403 (AC-55).
- Not built: R-49 (allowlist on the named API instead of on each Data storage).
- Tests (integrated run 2026-10-20): config-adapter-api 673, APISIX 189, ngsild 67, all other
  config adapter modules pass; portal-backend 1317/1317; authz-repository 22/22 (unit tests from
  a copy of the pom: jacoco 0.8.14, commons-io 2.15.1 and spring-boot-testcontainers are not in
  the offline repository); portal-frontend 288/288 in the changed areas, eslint clean, `tsc` 40
  errors only in files that this change does not touch; Lua 117/117; OPA 430/430. Not run:
  integration tests (no Docker), smoke test.

**Fixes after verification Run 7 (2026-10-21): X-1 to X-4, R-20, R-29, R-31, R-23 (part)**

- X-1: the platform PATCHes (PAUSE, PROVISION with the switch off, RECONCILE pause and resume)
  send `Link: <internal URL of the context>` (`ScorpioClient.patchSubscription` takes the
  subscription). The internal URL comes from the stored `jsonldContext`: the part after
  `/jsonldContexts/` must parse as `NgsiLdContextId`, else no `Link` (core context, or a value of
  another form). New property `ngsild.context.internal.base` (`NGSILD_CONTEXT_INTERNAL_BASE`,
  required; default in `application.properties` = the default of
  `apisix.ngsild.context.internal.base`, so the deployment needs no change when it keeps that
  default; `DEPLOYMENT.md`, dev compose). Tests: `NgsiLdSagaHandlerTest`
  `#sendsTheInternalContextOfTheSubscriptionWithThePatch` (type context, core context, forged
  value), `#resumeSendsTheInternalContextOfTheSubscription`, `NgsiLdSettingsTest`.
- X-2: `subscription_context` always writes `jsonldContext` = the public URL below the named API
  of the request, also when the client sent another accepted form: no client string goes to the
  broker. A `jsonldContext` that is no context of the Dataset → 400 here too. Slugs in public
  context URLs and in the request path must have the shape of a named API slug
  (`rules.valid_slug`: lower-case letters, digits, inner hyphens, at most 32 characters).
  Deviation from section 12 "Q23, plugin side": the client string is no longer kept.
- X-3: `t/test_handlers.lua` loads `ngsi-ld-guard.lua` with stubs for `apisix.core`,
  `resty.http`, `resty.lrucache`, `resty.jit-uuid` and `ngx`. It checks the switch: off → 403 for
  create (anonymous and logged in, also without the key) and PATCH, no broker call; off → GET,
  list and DELETE reach the broker; on → the gate lets create and PATCH pass. Mutation check: the
  test fails when either gate is removed. Smoke test section 11c: switch off, release, anonymous
  create and PATCH → 403, GET → 200, no resume after one RECONCILE interval (AC-56); switch on,
  release, resume; the next notification has short attribute names (X-1).
- X-4: not fixable in this branch alone: the patched image and the compose change are in
  `feat/ngsild-release-images` (Q22, other session). The smoke test fails at the start with a
  clear message when `civitas-scorpio` does not run a patched image. Merge order: this branch
  first, then `feat/ngsild-release-images` (it still has the lock of R-46 in the plugin and must
  take the plugin from here); run the smoke test after both.
- R-20: generic 403 detail "the host name cannot be resolved"; the plugin logs the resolver
  error (WARN). Lua test with a resolver error that names a DNS address.
- R-29: the allowlist text (`NgsiLdConfiguration`, `datasink.schema.json`, generated
  `datasink.ts`) says that `*` is a whole host label (E5).
- R-31: the dev seed gives the DataArchitect test role `DATASET_SUBSCRIPTION_MANAGE`. Open: the
  operation MANAGE in the authorization data model (`agent-context`).
- R-23: see section 13, Run 4 (CI job in `feat/ngsild-release-images`; handler harness here).
- Not done, needs a decision: R-49 (allowlist on the named API, a feature of its own) and Y-4 of
  civitas-core-deployment#397 (one port rule for notification targets, `/refine-spec 2547`).
- Tests (2026-10-21, after a restart of the machine with a new Maven repository): config
  adapter all modules BUILD SUCCESS (api 675, APISIX 189, NiFi 574, ngsild 70, others as before);
  portal-model 63; portal-backend 1317/1317 (with `-Dmodel-forge.version=0.1.0`, the Model Forge
  of this tree: the SNAPSHOT in the registry is built from `develop` and already has the HTTP
  connector, so `ConnectorJsonTest` fails against it); Lua 120/120; OPA 430/430. Not run:
  frontend (only a comment in a generated file changed), authz-repository (no change),
  integration tests and smoke test (no Docker).

**Built (2026-10-22): the subscription rules in OPA (D10), R-49, T-4, T-5, T-7, T-8**

- OPA decides the access to a subscription (anonymous → 403, another Dataset → 404, another owner
  → 404 unless manager), "Enable subscriptions", the form of the user ID, the ID of a new
  subscription, the notification target (with the resolved addresses), the lifetime of anonymous
  subscriptions, and the subscriptions of each broker page of `GET /subscriptions` (#2544, D10).
- R-49 (AC-49), the allowlist of notification targets is on the named API:
  - Data: `named_apis.notification_allowlist`, `text[]`, not null, default empty (migration
    `V1_2_31__named_api_notification_allowlist.sql`). Existing named APIs start with an empty list:
    the entries of the old sink configurations are not moved (secure default, section 7).
  - portal-backend: optional in the input DTO (absent → empty), always in the output. Each entry
    must pass `NotificationAllowlistPattern` (E5); at most 100 entries; a non-empty list on a
    standard other than NGSI_LD → 400. It changes only in DRAFT, as the switches. The saga payload
    has `namedApis[].notificationAllowlist`.
  - The NGSI-LD Data storage has no allowlist: its configuration accepts only `element` and
    `entityType` (an allowlist → 400). Removed from `datasink.schema.json`, `datasink.ts`,
    `NgsiLdConfiguration(Output)` and `NgsiLdSinks`. A stored sink configuration from before
    R-49 can still have the field; the portal and the adapters read it without error and do not
    use it.
  - Config adapter: the APISIX adapter writes `notification_allowlist` on every NGSI_LD route from
    the named API of the route, with no union; also on UPDATE_ROUTE; RESTORE_ROUTE puts back the
    old value. The NGSI-LD adapter did not read the allowlist.
  - portal-frontend: the field "Notification targets" is on the NGSI-LD API page, below the
    switches, with the accessibility work of R-32; the API card shows the entries. The field is
    removed from the pipeline editor.
- T-4: config-adapter-ngsild uses `apisix.ngsild.context.internal.base` when
  `ngsild.context.internal.base` is not set, so that the two values cannot differ;
  `application.properties` no longer sets the own value (the Helm deployment sets only the APISIX
  value). Tests in `NgsiLdSettingsTest`.
- T-5: smoke test 11c unstages the Dataset before the PATCH of the named API and checks the answers.
- T-7: plugin test for the slug check of `parse_path`. T-8: the Javadoc of `scorpioBody` is back
  above its method.
- Smoke test: the allowlist is on the named API; new checks (allowlist on the API, allowlist in a
  Data storage → 400, `http://localhost/` on the API → 400, guard key on the route of P).
- **Not done:** T-6 (a new Data structure version and the stored `jsonldContext`; needs
  `/refine-spec 2547`); R-31 (operation MANAGE in the authorization data model, repository
  agent-context); the end-to-end checks of AC-30 (R-35) and the smoke test (both need the dev
  environment with the patched Scorpio of Q22).
- **Tests of this run (2026-10-22, #2543 to #2547, on the common working tree):**
  Rego 501/501 (`opa check --strict`, `opa fmt` clean; 71 new tests in `ngsild_test.rego`, the
  shared target vectors included); Lua 134/134 in the APISIX image `apache/apisix:3.17.0-debian`;
  mutation checks: 8 plugin mutants and 9 Rego mutants killed; config adapter api 684, APISIX
  193, NiFi 577, ngsild 72 (`verify -DskipITs`, spotless and PMD); NiFi processors 113
  (`AttributeCasesTest` 16); portal-backend 1353/1353; Model Forge runtime 438 (66 skipped,
  Docker); portal-model 63; portal-frontend vitest 1491 passed (25 skipped), eslint clean, `tsc`
  40 errors only in files that this run does not touch. Not run: integration tests
  (Testcontainers), smoke test.

### civitas-core-platform#2548

- config-adapter-ngsild: PAUSE, UNPROVISION, RECONCILE, and **PRUNE** (new; moved to the create saga by the refinement of 2026-10-15): deletes
  the entities and the history of entity types that are no longer in the Data storages. This
  replaces a list of removed sinks, which the portal does not send. (A Dataset without any NGSI-LD
  Data storage left cannot occur: a provisioned Data storage is removed only with the Dataset.)
- config-adapter-flowable: gated steps in create, update, unrelease and delete; new
  `ngsild-reconcile.bpmn` with a timer from `ngsild.reconcile.interval`.
- authz-repository: the dataset-pool response carries the Dataset status, which RECONCILE needs to
  resume subscriptions only of released Datasets.
- The platform pause marker is the `receiverInfo` entry `X-Civitas-Paused-By-Platform`; resume
  removes it. The create-saga compensation deletes nothing, because PROVISION creates nothing.

### 12.8 Integration test and live findings

`dev-environment/ngsi-ld/smoke-test.sh` against the running dev environment (APISIX 3.17 with the
plugin, OPA, Scorpio 6.0.1 default tenant, NiFi, config adapter, portal-backend): **61 of 61 checks
passed** (2026-10-15), with two Datasets P (open data, pipeline) and W (private, API only). Covered:
AC-3, AC-5, AC-7 to AC-14, AC-16 to AC-22, AC-24 to AC-29, AC-31 to AC-34, AC-38 to AC-42
(AC-18 only for upsert and DELETE). Not covered by the smoke test: AC-1/AC-2 (unit tests; Helm
not built), AC-23 (history off), AC-30 portal part (unit tests), AC-35/AC-36 (RECONCILE unit
tests only), AC-37 (PRUNE unit tests only).

Findings against the real Scorpio 6.0.1, fixed:
- Scorpio rejects `Content-Type: application/json; charset=utf-8` with 415. The config adapter sends
  bodies as bytes with plain `application/json`; the test fake now enforces it.
- `count=true&limit=0` returns `NGSILD-Results-Count: 0`. The plugin counts with `limit=1`.
- Unknown members in a subscription PATCH are rejected (400), and a PATCH of `notification`
  replaces the whole member and must not contain read-only members (`status`, `timesSent`, …). The
  platform pause marker is therefore a `receiverInfo` entry (Decision log); PAUSE and RECONCILE send
  the full notification without read-only members.
- The history is written asynchronously; a Temporal query right after a write can miss the value
  (expected, D-d).
- A Scorpio query with a `Link` header to an internal context URL took about 30 s once (context
  load); later calls were fast. Measure in the PoC.

Dev environment fixes: the Flyway target query in `start-portal-dev.sh` failed on a fresh database
(`set -e`); now tolerant. A stale `config-adapter-application-1.0.2.jar` in `target/` was copied
into the Docker image by the wildcard `COPY`; delete stale jars before `docker compose build`.

### 12.9 Follow-up work found

- Helm chart for Scorpio and APISIX custom plugin in civitas-core-deployment (civitas-core-deployment#397, see notes).
- `body_filter` buffers every JSON response without a size cap; `/attributes?details=true` makes one
  broker call per type and attribute. Measure in the PoC.
- No DNS rebinding check in the plugin; the egress NetworkPolicy must block private ranges.
- `tsc` reports type errors in 11 frontend test files that are already broken on `develop`.
- `Dockerfile` of the config adapter copies `config-adapter-application-*.jar` with a wildcard; two
  jars in `target/` give a wrong image. Proposal: copy one fixed name.
- On a fresh portal database the init user gets no Keycloak `external_id` when the config adapter
  is not yet running; OPA then answers `missing_user_context`. Existing behaviour of the dev
  environment, not of this feature.

### 12.10 Fixes after the verification (2026-10-15)

Findings of section 13, after `/refine-spec` (Decision log E1–E9):

| Finding | Fix | Work item |
|---|---|---|
| F-1 (AC-30) | Plugin resolves target hosts (A, AAAA, with search domains) and rejects private, cluster and reserved addresses, also on DNS errors (fail closed). Config key `resolve_targets`, property `apisix.ngsild.resolve-targets` (default true; the dev environment sets false, because its test targets are docker aliases with private addresses) | #2547 |
| F-2, F-3 (AC-37) | PRUNE in `dataset-create.bpmn` after PROVISION, gated by `hasNgsiLdSink`; `dataset-update.bpmn` has no NGSI-LD step again | #2548 |
| F-4 | `receiverInfo` as single object or array, in requests and responses | #2547 |
| F-5 (AC-1) | Stage and release rejected with NGSI-LD off | #2543 |
| F-6 (AC-3, AC-4) | `@context` only for the exact pinned version URN in status AVAILABLE | #2542 |
| F-7 (AC-43) | Plugin inserts the context of the entity type into writes without context; type from the body, else from the ID | #2545 |
| F-8 | One rule set for targets in plugin, backend and frontend; `*` only as whole labels; same length and count limits. The portal rejects IPv6 entries completely (stricter than the plugin) | #2547 |
| F-9 (AC-6) | `PutNgsiLdEntity` checks values against `Value Schemas` and `Required Attributes` (own implementation of the draft-07 subset, no new dependency) | #2543 |
| F-10 (AC-38) | History deleted through `POST /temporal/entityOperations/query` with `idPattern`, also for entities that no longer exist | #2548 |
| F-11 | Prefix check before every delete | #2548 |
| F-12 | Owner part of subscription IDs masked in logs; no broker body in exceptions or saga errors | #2548 |
| F-13 | Rego: CREATE-only and UPDATE-only blocked for upsert and PUT, AC-32, AC-12 anonymous, more blocked paths. Smoke test: users without Permission and with read only (AC-8, AC-15, AC-25, AC-27), AC-43, AC-44, AC-12 anonymous | #2544, #2547 |
| F-14 | Copy of `dev-environment/.env.local` removed from the worktree | – |
| F-15 | Resume only unexpired subscriptions; reconcile timer deployed only with the `ngsild` handler, disabled adapter logged at INFO; NiFi `Max Retries` (5); GeoJSON `features[]` filtered for `join`; MANAGE hidden in the Permission grid when NGSI-LD is off; anonymous limit `max_anonymous_subscriptions` (AC-44); `POST /temporal/entityOperations/query` allowed | #2543, #2545, #2547, #2548 |
| E7 | A client PATCH with `isActive` removes the platform marker (the plugin sends the stored notification without it) | #2547 |

Smoke test after the fixes (2026-10-15, full dev environment rebuilt, NiFi restarted): **74 of 74
checks passed**, including the new checks for AC-8, AC-12 (anonymous 401), AC-15, AC-25, AC-27,
AC-43 and AC-44. Not in the smoke test: the DNS check of targets (off in the dev environment; unit
tests only), AC-23, AC-35, AC-36, AC-37 (PRUNE in the create saga: unit and BPMN tests).

Known limits after the fixes: `DELETE /entities/{id}/attrs/{attr}` without a `Link` header gets no
context from the plugin; regular expressions from a Data structure (`pattern`) run without a time
limit in the NiFi processor; anonymous subscriptions that expired but are still listed by Scorpio
do not count against the limit.

### 12.11 Fixes after the second verification (2026-10-15): G-1, G-3

| Finding | Fix | Work item |
|---|---|---|
| G-1 (Critical, AC-37) | `EntityCleanup.kept()`: an entity with several types stays when at least one type is kept; an entity whose type cannot be read stays too (PRUNE deletes only what it can attribute to a removed type). UNPROVISION still deletes everything (checked live: entities and subscriptions of P gone, W untouched). Tests: multi-typed kept and deleted, unreadable type kept | #2548 |
| G-3 (AC-17, AC-43) | Plugin: the type part of the entity ID (`urn:ngsi-ld:<ds>:<type>:<id>`) must be an entity type of the Dataset and, when the body names types, one of them; also for a path ID only (PATCH). 400 otherwise. Unit test allowed and blocked; smoke test check | #2545 |
| G-3, consequence | ID rule of C1 in `NgsiLdIds` and `PutNgsiLdEntity`: rule 2 applies only to a URN of the same type (`urn:ngsi-ld:<entityType>:…`); any other value, also a URN of another type or of another Dataset, becomes `<prefix><entityType>:<value>`. Otherwise the Pipeline could write IDs that the API then rejects. Tests changed (other Dataset) and added (other type) | #2543 |

Smoke test: the unrelease steps now repeat until the Dataset is READY (the portal rejects an
unrelease while the previous release saga is pending; the test did not check the response before).
Result after the fixes: **77 of 77 checks passed**. G-12 (flaky Lua test, JSON key order) is still
open; it failed once in two runs and is not related to these fixes.

G-12 fixed afterwards: the cause was the test helper `T.eq` in `t/run.lua`, which compared tables
through their JSON encoding, and cjson writes the keys of a Lua table in no stable order. `T.eq` now
compares tables by content (`T.deep_equal`, own test). The plugin code is unchanged. 92 of 92
tests passed in 10 of 10 runs in `apache/apisix:3.17.0-debian`.

### 12.12 Fixes of the remaining findings of the second verification (2026-10-15)

| Finding | Fix | Work item |
|---|---|---|
| G-2 | The plugin fetches every response that it must filter itself (access phase) and answers 502 "response could not be checked" when it cannot decode, encode or size-check it. Error answers of the broker pass through | #2544 |
| G-4, AC-45 | Unrelease and delete skip `pause-ngsild` / `unprovision-ngsild` with a WARN when the `ngsild` handler is not registered (`SagaStepDelegate.skipWithoutHandler`); the portal does not block them | #2548 |
| G-5 | Plugin checks `format` date-time, date, time itself (same forms as the Pipeline) and strips other formats before the schema library; empty `[]` and `{}` strictly; the Pipeline checks the GeoJSON `type` like the plugin | #2543, #2545 |
| G-6 | `PutNgsiLdEntity` property `Pattern Timeout` (default 100 ms, 1 ms–60 s); over the deadline → that record to failure | #2543 |
| G-7 | `ngsild.history.enabled` (env `NGSILD_HISTORY_ENABLED`): with history on, a 400 or 404 of the temporal query or delete fails the saga; a 207 batch delete with errors other than "not found" fails | #2548 |
| G-8 | DNS answers cached 60 s; anonymous create under a per-Dataset lock (shared dict `ngsi-ld-guard-locks`, missing → 503); count stops at the limit. Rate limiting: Operator (APISIX global rule) | #2547 |
| G-9 | `::ffff:0:0/96` blocked; README: resolver of the APISIX pod, DNS rebinding only stopped by the egress NetworkPolicy | #2547 |
| G-10 | Portal accepts only printable ASCII in allowlist entries; specific messages for localhost, internal and single-label hosts, IPv6 | #2547 |
| G-11 | OPA: separate patterns for collection and item (`entities`/`entity`, `attrs`/`attr`, `subscriptions`/`subscription`, `types`), only the methods of the standard; temporal only `temporal/entities[/{id}]`. Plugin schema `entity_types` minItems 1 | #2544 |
| G-13 | With NGSI-LD off, a metadata update of a released NGSI-LD Dataset is rejected (AC-1); Manage hidden in /permissions; NGSI-LD confirmation text without "table"; DEPLOYMENT.md timer note | #2543, #2548 |
| G-14 | Shared allowlist test vectors `apisix-plugins/ngsi-ld-guard/t/target-cases.json` (130 entries, 18 targets) read by plugin, backend and frontend tests; Testcontainers IT for the exact-pin query (3/3 with Docker); Rego tests for `PATCH attrs/{attr}`, `entityOperations/update` and the new blocked methods; BPMN tests for unrelease and delete without the handler; INFO-log test of a disabled adapter | #2542, #2544, #2548 |
| Known limit 12.10 | `/entities/{id}/attrs[/{attr}]` without context: the plugin sets a `Link` header with the context of the type in the ID | #2545 |
| Follow-up 12.9 | Plugin cap `max_response_bytes` (10 MiB) for every response it reads; over → 502 | #2544 |
| Follow-up 12.9 | Config adapter `Dockerfile`: the build fails unless exactly one application jar matches | – |

The portal stays deliberately stricter than the plugin for 9 allowlist entry forms (IPv6, `*` in
the last two labels or in the path, query, fragment, non-ASCII, no-break space, upper-case scheme);
the shared test vectors mark them with `portalValid: false`.

Results: smoke test **77 of 77** after rebuilding the dev environment; frontend 2956 tests, plugin
103 (3 of 3 runs), Rego 425, NiFi 28, portal-backend 1253, config adapter full build with tests.
APISIX logs errors about `syslog` and `prometheus-cache` at start; they appear with the unchanged
`develop` configuration too and are not related to this feature.

Still open, by decision: public suffixes in wildcard entries (G-10), regex dialects (G-5), rate
limiting by the Operator (G-8), `/attributes?details=true` cost (PoC), `tsc` errors of `develop`,
the dev-only missing `external_id` after a failed first start. civitas-core-deployment#397 (deployment repository) is not
built.

### 12.13 Fixes of the third verification (2026-10-15): H-1 to H-11

| Finding | Fix | Work item |
|---|---|---|
| H-1 (Critical) | Plugin, two layers: `pick`/`omit` together with `join`/`joinLevel` → 400 (query and POST query body); the response filter fails closed — "own Dataset" only from an `id` (or object reference) with the own prefix; embedded objects without it are replaced by the bare Relationship or removed; top-level elements and GeoJSON features without it are removed (with `join`), a single foreign entity → 502. **Checked live** with the attack shapes of the verification: all 400 or no data of W | #2544 |
| H-2 | OPA: `_open_data_anonymous_only` on `subscriptions`; a logged-in caller without READ gets 403 (checked live); reads (GET and POST queries) stay open. 4 new Rego tests | #2547 |
| H-3, H-9 | ID rule in `NgsiLdIds` and `EntityMapper` (same code path, same edge cases): own prefix kept only with the expected type part and a local part; otherwise the prefix is stripped and rule 3 applies; empty rest, whitespace and non-URI characters → failure. `42` and `urn:ngsi-ld:<type>:42` give the same ID on purpose (same entity). Relationships from the Pipeline stay inside the Dataset (known limit) | #2543 |
| H-4 | Broker `Link` values with `rel="next"`/`"prev"`/`"previous"` removed | #2544 |
| H-5 | NiFi copies the plugin format rules; shared vectors `t/format-cases.json` (30 cases) read by the plugin test and the NiFi test | #2543, #2545 |
| H-6 | `PATCH …/attrs` and attribute fragments use the type of the ID, also with `Link`/`@context` | #2545 |
| H-7 | The plugin removes `Authorization`, `Cookie`, `X-Userinfo`, `X-Access-Token`, `X-Id-Token` before forwarding; its own broker calls send only `Accept`, `Link`, `Content-Type` | #2544 |
| H-8 | `SagaHandlerRegistry.markDisabled`; `skipWithoutHandler` skips only for an adapter disabled on purpose, a handler that failed to start makes the step fail | #2548 |
| H-10 | Subscription row hidden with NGSI-LD off; only an `entityType` change of an NGSI-LD Data storage needs `confirmDataLoss` (own text and dialog, en/de); the frontend gives the same specific reasons as the backend for invalid allowlist entries | #2543, #2547 |
| H-11 | Tests: create saga fails at `provision-ngsild` without the handler; `SagaStepDelegate` disabled/failed/registered; temporal 404 with history on; `DataPermissionsTab` with NGSI-LD off | #2543, #2548 |

Results: smoke test **77 of 77**; frontend 2979 tests, plugin 113 (3 of 3 runs), Rego 429, NiFi
(all module tests), portal-backend 1255, config adapter full build with tests. The test data that
the verification left for H-1 and H-2 was used for the live check and then deleted (both Datasets,
entities 0 in the broker).

Dev-environment incident during this round, not a product fault: the docker tmpfs ran full; Kafka
stopped, and the Flowable reconcile timer job stayed locked by the crashed instance for its lock
time (1 h). After freeing space, restarting Kafka and releasing the lock, everything ran again.
Flowable would have taken the job back by itself after the lock time.

### 12.14 Fixes H-12 and H-13 (2026-10-15)

| Finding | Fix | Work item |
|---|---|---|
| H-12 (High) | **Reworked on request of the developer:** a Mapping outputs only the fields of its target. Each mapping step ends with one more `UpdateRecord` that rebuilds the record from the target fields the Mapping writes (`recordOf(...)`, `CompiledMapping.projection()`, `RecordMappingStage`); no new dependency. The first fix (`Unknown Fields` in `PutNgsiLdEntity`) is reverted, so the NGSI-LD Data storage always rejects unknown fields (AC-6). Tests: `CompiledMappingTest` (7, incl. `device_ext_id → id`), projection assertions for PostGIS, NGSI-LD and FROST, flow-builder counts adapted; config-adapter-nifi 550, `PutNgsiLdEntityTest` 33 | #2543 |
| H-13 | UML modeler (portal-frontend): the JSON Schema import/export keeps `format` and the property keywords the editor does not edit (e.g. `x-core-ngsi-type`), also for many-valued attributes; String attributes get a "Format" selection with "URI (reference to an entity)" and "Time", so a `ref…` attribute with format `uri` becomes a Relationship. Tests: round trip and selection | #2542 |

Not run end to end after these fixes (the H-12 projection was checked against the real NiFi 2.9.0
processors in a throwaway harness only): the dev environment of the sandbox was removed with the
worktree; the developer now runs it on the host (`feat/ngsi-ld-lean`).
Committed 2026-10-19 (rebased on `develop`).

### 12.15 AC-46: several Pipelines write into one NGSI-LD Data storage (2026-10-15)

| Area | Change |
|---|---|
| portal-backend, DB | Migration `V1_2_27__pipeline_data_sinks.sql`: join table `pipeline_data_sinks` (like `pipeline_data_sources`), existing links copied, column `data_sinks.pipeline_id` dropped. Only NGSI_LD may be shared; PostGIS and FROST keep one Pipeline. Removing a Pipeline removes only its own link |
| portal-backend, API | `DataSinkOutputDTO.pipelineId` → `pipelineIds` (list). `api/portal-backend/openapi.yaml` is generated and must follow (CI bot) |
| portal-backend, rule for all types | Deleting a Data storage that any Pipeline still writes into returns 409 (stricter than before, all types) |
| portal-frontend | A new NGSI-LD node with an entity type that another Pipeline already stores offers "Write into this storage"; a change to a shared storage marks the other Pipelines unsaved; Save All updates the storage once and keeps a storage that another Pipeline still uses (en/de texts, editor DOCUMENTATION.md) |
| config adapter | Each Pipeline gets its own `PutNgsiLdEntity` (ids from the process group, no collision). `Required Attributes` only when exactly one Pipeline writes into the sink (Decision log); the update saga sets or removes it when a second Pipeline comes or goes. The guard config lists a shared sink once. Writes use `upsert?options=update` (merge) |
| dev-environment | Smoke test: second SQL source and second Pipeline into the same NGSI-LD Data storage; checks that the entity holds the location of the second and the temperature of the first Pipeline |

Tests: portal-backend and portal-model unit 612, integration tests with Testcontainers (Pipeline 101, DataSink 66, Cascade 9, ExactPin 3, all passed, incl. the migration); frontend 3005; config adapter and NiFi full builds with new tests (`NifiSagaHandlerTest`, `NgsiLdSinkStageTest`, `NgsiLdSinksTest`, APISIX, `PutNgsiLdEntityTest`). Not run end to end (dev environment on the host). Committed 2026-10-19.

## 13. Verification

> 2026-10-22: D10 changed the design of the guard plugin (11.0). The results below for
> #2542, #2544, #2545, #2546 and #2547 are for the plugin before D10. `/verify` runs again after
> `/implement`.

### Run 8 — civitas-core-platform#2542 and #2547, after the fixes of Run 7 (2026-10-21)

**Date:** 2026-10-21 · **Commit:** `d11e75ae` + working tree (not committed); Q23 patch: working
tree of `civitas-core-platform-q22` · **Checked by:** Claude Opus 5.5 (two sub-agents, one for
each work item) for linneweber@kernblick.de

Scope: the fixes of section 12 "Fixes after verification Run 7" of #2542 (X-5, X-6, X-7, W-5) and
#2547 (X-1 to X-4, R-20, R-29, R-31, R-23 part), with regression of D8, D9, AC-3, AC-4, AC-12,
C3, C8 to C10, AC-24 to AC-32, AC-44, AC-55, AC-56, the Q23 contract, R-43, R-46. Read only. No
Docker access (permission denied on the socket) and no `resty`: the smoke test, the integration
tests, the Scorpio image build and `CivitasJsonldContextTest` did not run. The agents numbered
their findings separately; they are T-1 to T-3 (#2542) and T-4 to T-8 (#2547) here.

**Tests run** (both agents; each ran Maven in its own modules)

| Area | Result |
|---|---|
| config-adapter-api, config-adapter-nifi (`mvn -o -Drevision=1.0.2 -pl … test`) | 675, 574, 0 failures |
| config-adapter-apisix, config-adapter-ngsild | 189, 70, 0 failures |
| portal-backend (`-Dconfig-adapter.version=1.0.2 -Dmodel-forge.version=0.1.0`) | 1317/1317 |
| ngsi-ld-guard Lua (`t/run.lua`) | 120/120 |
| OPA | 430/430 |
| Mutation checks (copy of the plugin in `/tmp`) | create gate, PATCH gate, missing key as "on", `valid_slug` always true, client `jsonldContext` kept, no slug check in `context_internal`: a test fails each time. Slug check removed from `parse_path`: no test fails (T-7) |
| `bash -n smoke-test.sh` | OK |

X-6 checked independently: the keys of `V20250913.1__corecontext19.sql` (Scorpio checkout in
`~/.cache`, commit `2ba897a`) against `ngsi-ld-core-terms-v1.9.txt`: 203 against 209, the
difference is exactly the six terms of `NOT_IN_BROKER_CORE`; Scorpio has no term that the
platform list lacks.

#### civitas-core-platform#2542

| AC / item | Result | Evidence |
|---|---|---|
| X-5 | passed | D9 text and Javadoc; `name` not in the term list; `NgsiLdCoreTermsTest#knowsTheCoreTermsThatTheBrokerDoesNotDefine` |
| X-6 | passed (unit), with T-3 | `NgsiLdSchema.attributeTypes` (APISIX and NiFi paths), entity types (all core terms), context document; `NgsiLdSchemaTest#rejectsMemberNamesOfNgsiLdAsAttributes`. The decision is consistent |
| X-7 | code read only, with T-2 | Smoke checks `Feature` → 400, no own term for `status`/`location`, login → 403 for the list: correct and would pass |
| W-5 | passed (unit), with T-1 | `NgsiLdContextIdTest#ofRejectsInvalidParts`; `parse` checks before it constructs |
| AC-3 | code read only (rules and OPA passed) | Lua, Rego as in Run 7 |
| AC-4 | passed (internal endpoint); named API path code read only (T-2) | `NgsiLdContextServiceTest#rejectsDraftVersion`, `#rejectsOldDraftPinOfAvailableVersion` |
| AC-12 | passed (rules, OPA); handler and smoke code read only | `test_path_query.lua`; Rego `test_ngsi_ld_unmapped_requests_denied` |
| D8 | passed | `NgsiLdContextServiceTest#rejectsInvalidId`, `NgsiLdContextIdTest` |
| D9 / C9 | passed (unit) | `NgsiLdCoreTermsTest`, `NgsiLdSchemaTest`, `DataSinkServiceTest#shouldRejectCoreTermAsEntityType`, `NgsiLdContextServiceTest#noOwnTermForCoreTerms` |
| C3 | passed (Lua, NiFi) | Lua "@context: public form below any named API of the dataset only (D1)" |
| C8 | passed (unit) | `DataSetAssemblerTest`, `NgsiLdContextServiceTest#linksBelowNamedApi` |
| C10 | passed (unit) | `NgsiLdContextControllerTest` |

Earlier findings: X-5, X-6, X-7 (with T-2) and W-5 fixed.

##### Findings

**T-1 · Low · Since W-5, an invalid stored sink configuration breaks the Dataset GET (500)**
Steps: an NGSI_LD sink configuration in Model Forge whose `element` is no versioned CORE URN or
whose `entityType` does not match the pattern (only by a direct write to Model Forge; the portal
checks both at save); `GET /datasets/{id}`, or stage, release, unrelease. · Expected: the response
comes, without a link for that sink. · Actual: `NgsiLdContextService.contextType` takes the values
unchecked, `NgsiLdContextId.of` throws `IllegalArgumentException`, no handler → generic 500. No
test. Defence in depth only. Also NiFi `NgsiLdSinkStage.bind` → `contextUrl` can throw outside the
`try` of `parseSpec` (generic saga failure, not `INVALID_PAYLOAD`).

**T-2 · Low · Two new smoke checks (X-7) cannot fail on the rule they name**
1. The Draft check asks P for `<Draft URN>:WeatherObserved`; the ID is not in the configuration
   of P, so the plugin answers 404 (ID rule, AC-12) and never asks portal-backend. It would pass
   without the AC-4 rule. Better: call `/v1/contexts/<Draft URN>:<type>` inside the dev network,
   and assert that `DRAFT_URN` is not empty.
2. Section 5b asserts only "not AVAILABLE"; a setup error gives the same result. Check that
   `$M_ELEMENT` is set, that the sink was created, and if possible the saga error text.

**T-3 · Low · The X-6 list is not tied to the deployed Scorpio version**
The reminder is only in D9 and the Javadoc; no test or upgrade note next to the Scorpio image
tag. `NgsiLdCoreTermsTest` checks 4 of the 6 names; no test asserts that the six are a subset of
the term list. The list is correct today.

##### Missed edge cases (candidates for `/refine-spec`)

- T-1: what the Dataset view does with a stored sink configuration that is not valid.
- The portal does not check attribute names (member names and the six X-6 terms) when the
  NGSI-LD Data storage is saved; the first check is the release (as for W-4, now six more names).
- A Data structure version with one of the six terms can be AVAILABLE; its context has no term
  for that attribute, but no NGSI-LD API can use it. Write this down.

##### Security check

- Permissions: no change since Run 7; Lua and OPA cover allowed and blocked — passed.
- Input: `NgsiLdContextId` checks its parts when built and when parsed; T-1 is a read path without
  a check (fail closed with 500) — passed, with T-1.
- Errors and logs: new messages name only the rejected name — passed.
- Defaults, secrets and URLs: no change — passed.
- TR-03187: W-1, W-3, W-12 met; W-16 unchanged; AR-16 in civitas-core-deployment#397.

##### Recommendation

Ready for review: **yes**. No Critical, High or Medium finding is open; T-1 to T-3 are Low. Run the
smoke test with the patched Scorpio before the merge. The security review of the whole feature
(11.7) is still required in the MR.

#### civitas-core-platform#2547

| AC / item | Result | Evidence |
|---|---|---|
| AC-24 to AC-31 | passed (unit) | Lua tests as in Run 7 |
| AC-32 | passed (OPA) | Rego `test_anonymous_not_open_ngsi_ld_subscription_denied` |
| AC-44 | code read only | no count, lock or shared dict; smoke 8b not run |
| AC-55 | passed (unit), E2E code read only | Lua `test_handlers` (3 tests, mutants killed); `ApisixSagaHandlerTest#shouldWriteSubscriptionsEnabledPerRoute`, `#shouldWriteSubscriptionsEnabledOnUpdate`. Smoke 11c cannot pass (T-5) |
| AC-56 | passed (unit), E2E code read only | `NgsiLdSagaHandlerTest#releaseWithSubscriptionsOffPausesTheActiveSubscriptionsOfTheDataset`, `#pausesAndNeverResumesWhileSubscriptionsAreOff`. Smoke 11c: T-5 |
| Q23 contract (plugin, adapter ↔ patch) | failed | T-4. Plugin and adapter are correct for the dev configuration |
| R-43, R-46 | passed (unit) | as AC-55, AC-56; no `resty.lock`, no `max_anonymous_subscriptions` |
| X-1 | passed (unit), E2E code read only | `NgsiLdSagaHandlerTest#sendsTheInternalContextOfTheSubscriptionWithThePatch`, `#resumeSendsTheInternalContextOfTheSubscription`, `NgsiLdSettingsTest#requiresTheInternalContextBase`. Wrong value in a Helm installation: T-4 |
| X-2 | passed (unit, probe, mutation) | Lua Q23 test; probe below |
| X-3 | failed (smoke part) | handler harness passes, mutants killed; smoke 11c: T-5 |
| X-4 | code read only | image check at the start of the smoke test is correct (records a FAIL, continues); merge order only in section 12 |
| R-20 | passed (unit) | generic 403 detail; WARN log with the resolver error only |
| R-23 | code read only | `run.lua` loads `test_handlers`, so the CI job of `feat/ngsild-release-images` runs it; the swap of `_G.ngx` is safe under `resty` (not run). Response filter and rewrites still untested |
| R-29 | passed | texts match `NotificationAllowlistPattern` |
| R-31 | passed (seed) | MANAGE in the authorization data model stays open (agent-context) |

Probe (`/tmp/v2547r8-probe/probe.lua`): accepted are the own slug, another valid slug (both
rewritten to the request slug) and the internal form. 400 for upper case, `%2f`, trailing slash,
query, fragment, encoded ID, leading or trailing `-`, 33 characters, `x>, <https:evil…`, CR LF,
upper-case scheme, the base of another Dataset, an unknown ID, the context of another type than
the selector. The client string never reaches the broker.

Q23 contract, read against the patch and the upstream source: the plugin keeps the contract on
create and PATCH. The adapter PATCH sends `application/json`, no body `@context`, and `Link` =
`<ngsild.context.internal.base>/<ID>` with a strictly parsed ID (no header injection, no foreign
host; a forged stored value gives no `Link`). On PATCH, upstream `HttpUtils.getContextFromPayload`
**loads** the `Link` URL; the patch does not change this. If Scorpio cannot load it, the PATCH
fails.

##### Findings

**T-4 · High · The Helm deployment does not set `NGSILD_CONTEXT_INTERNAL_BASE`: every platform pause and resume of a subscription with an entity type context fails**
Steps: `civitas-core-deployment-397`, `components/config-adapters/values/adapters/base-values.yaml.gotmpl:278-314`
sets `APISIX_NGSILD_CONTEXT_INTERNAL_BASE` and `NIFI_NGSILD_CONTEXT_INTERNAL_BASE` to
`http://apisix-gateway.<ns>.svc.cluster.local/v1/contexts`, but not `NGSILD_CONTEXT_INTERNAL_BASE`.
The adapter then uses the default `http://civitas-portal-backend:8089/v1/contexts`: no such service
in the deployment, and the Scorpio egress policy allows `@context` loads only to APISIX:9080.
· Expected: the adapter `Link` loads in the cluster. · Actual: the PATCH fails. Unrelease fails at
PAUSE (AC-33); PROVISION with the switch off fails (AC-56); RECONCILE cannot pause after loss of
READ or the end of open data and only logs WARN, so **notifications continue** to a client without
READ (security impact). Section 12 ("the deployment needs no change when it keeps that default")
is wrong for #397. No test covers a PATCH that Scorpio rejects because of the `Link`.
Fix proposal: the deployment sets `NGSILD_CONTEXT_INTERNAL_BASE` from the same value, with a
test; or the adapter reads `apisix.ngsild.context.internal.base`, so that the value cannot differ.

**T-5 · Medium · Smoke test 11c does not change "Enable subscriptions", so 11c cannot pass**
Steps: at the start of 11c, P is READY. `switch` sends `PATCH /datasets/$P` and discards the
answer; `DataSetMutationGuard.requireMutable` rejects every Dataset that is not DRAFT. · Actual:
the switch stays on: anonymous create gives 201, the client PATCH passes, RECONCILE resumes;
three checks fail, and the AC-56 flow and the X-1 check after a resume are not tested as
intended. Fix proposal: `POST /datasets/$P/unstage` before `switch`, and check the status of the
PATCH.

**T-6 · Medium · After a new Data structure version, subscriptions announce a context URL that answers 404, and a client PATCH without a context gets 400**
Steps (probe `/tmp/v2547r8-probe/probe2.lua`): a stored `jsonldContext` with `…:1.0.0:ParkingSpot`,
the Dataset built again with version 2.0.0 (unrelease, change, release). · Actual:
`rules.context_of` knows only the current IDs, so `GET …/jsonldContexts/<old ID>` → 404; receivers
cannot load the announced URL. A client PATCH without `jsonldContext` → 400 with the misleading
text "each entity selector must name the entity type…". The adapter still sends the old internal
URL (the old version stays AVAILABLE), so attributes that are new in 2.0.0 arrive as full IRIs.
Workaround: the client PATCHes the new `jsonldContext`, or creates the subscription again.
Candidate for `/refine-spec 2547`.

**T-7 · Low · The slug check in `parse_path` has no test**
A mutant without `valid_slug` in `parse_path` passes 120/120. `subscription_context` checks the
slug again, so this is not exploitable today; the slug also goes into the `Location` rewrite.

**T-8 · Low · The Javadoc of `scorpioBody` is now above `internalContext`**
`ScorpioClient.java:325-337`: two Javadoc blocks follow each other; `scorpioBody` lost its comment.

##### Missed edge cases (candidates for `/refine-spec`)

- The adapter PATCH now depends on loading the context. When the context endpoint is not
  reachable, unrelease fails at PAUSE and RECONCILE cannot pause. Before X-1 a pause needed no
  context load. Not in section 5.
- A subscription stored before X-2 with a forged `jsonldContext`, or in the old internal form
  (dev data only): the client PATCH and the adapter PATCH treat it differently. Delete such
  subscriptions in dev environments.
- Still open from Run 7: one switch per API but one set of subscriptions per Dataset; a renamed or
  removed named API (old slug gives 404); deploy authz-repository together.

##### Security check

- Permissions: the switch gate blocks create (anonymous, logged in, missing key) and PATCH without
  a broker call; GET, list, DELETE stay possible; bypass attempts (`POST/PUT subscriptions/{id}`,
  `PUT`/`PATCH /subscriptions`, `HEAD`, `OPTIONS` → 405; `Subscriptions`, `temporal/subscriptions`,
  `subscriptions/x/attrs` → 404) — passed.
- Input: slug rule and `jsonldContext` forms — passed; the adapter `Link` comes only from a strictly
  parsed ID below a fixed base — passed.
- Errors and logs: R-20 passed. A resolver that throws (the `pcall` path) is not logged (minor).
- Defaults: the switch is off everywhere; `ngsild.context.internal.base` has a default that does
  not fit the Helm deployment (T-4).
- Secrets and URLs: none — passed.
- TR-03187: W-1, W-3, W-12 met. W-16: the broker loads only the internal `Link` URL of the platform.
  T-4 weakens the access control on notifications (fail open pause).
- Secure Development Guide, section 4: authorization change, patch of a third-party component, T-4
  (notifications continue after loss of READ). Involve the security team in the MR.

##### Recommendation

Ready for review: **no**. T-4 (High) breaks the platform pause and resume in every Helm
installation and lets notifications continue after loss of READ. Fix T-4 (deployment or adapter),
fix smoke 11c (T-5), decide T-6 with `/refine-spec 2547`, then run the smoke test with the
patched Scorpio after both branches are merged (X-4), and run `/verify` again.

### Run 7 — civitas-core-platform#2542 (D9) and #2547 (R-43, Q23 plugin side) (2026-10-20)

**Date:** 2026-10-20 · **Commit:** `d11e75ae` + working tree (not committed) · **Checked by:**
Claude Opus 5.5 (two sub-agents, one for each work item) for linneweber@kernblick.de

Scope: the changes since Run 6. #2542: W-3, W-4 (D9). #2547: R-46, the plugin side of Q23 (read
against the Scorpio patch in the q22 worktree, `scorpio/patches/0001-keep-jsonldContext-of-subscriptions.patch`,
not committed), W-2, R-43 (AC-55, AC-56). Read only; nothing changed except this sub-section and
the `phase` of #2542. No Docker: the smoke test, the integration tests and the test of the
Scorpio patch did not run. The two agents numbered their findings separately; the findings of
#2542 are renumbered here to X-5 to X-7.

**Tests run** (both agents together)

| Area | Result |
|---|---|
| ngsi-ld-guard Lua (`t/run.lua`) | 117 passed, 0 failed |
| OPA (`opa test policy lib providers test data`) | 430/430 |
| config adapter (`install -pl api,apisix,nifi,ngsild -am`) | API 673, APISIX 189, NGSI-LD 67, 0 failures. NiFi 572/574 in the first run: 2 `NifiRestClientTest` timeouts from machine load (3 GB RAM, swap full); second run 106/106. Not a finding |
| portal-model install, portal-backend `test` | 1317/1317 (#2547 agent); 247/247 for the #2542 test classes |
| authz-repository (copy of the pom in `/tmp`) | 22/22 |
| portal-frontend vitest (`apis/`, `ApiCard`, `ApiConfigPage`, `namedApis`) | all passed (164 and 89) |
| Scorpio patch `CivitasJsonldContextTest` | not run: needs the Scorpio source and its Maven dependencies |
| Smoke test, integration tests | not run: no Docker |

#### civitas-core-platform#2542

Probe (throwaway, `/tmp/v2542-probe/probe.lua`): attack IDs against `rules.context_of` and
`rules.parse_path`.

| AC / contract | Result | Evidence |
|---|---|---|
| AC-3 | code read only (rules and OPA passed) | Rego `test_anonymous_open_ngsi_ld_reads_allowed`, `test_anonymous_not_open_ngsi_ld_context_denied`; Lua "GET jsonldContexts/{id}: only a context of an entity type of the dataset". Smoke not run |
| AC-4 | passed (internal endpoint), plugin path code read only | `NgsiLdContextServiceTest#rejectsDraftVersion`, `#rejectsOldDraftPinOfAvailableVersion`. No smoke check through the named API (X-7) |
| AC-12 (#2544) | passed (rules, OPA), handler code read only | `test_path_query.lua` "only GET jsonldContexts/{id} is open"; Rego `test_ngsi_ld_unmapped_requests_denied` |
| D8 context ID | passed | `NgsiLdContextServiceTest#rejectsInvalidId` |
| D9 / C9 (W-4) | passed (unit), with X-5, X-6 | `NgsiLdCoreTermsTest`, `NgsiLdSchemaTest#rejectsMemberNamesOfNgsiLdAsAttributes`, `NgsiLdSinksTest#rejectsCoreTermsAsEntityType`, `DataSinkServiceTest#shouldRejectCoreTermAsEntityType`, `NgsiLdContextServiceTest#noOwnTermForCoreTerms`, `#entityTypeTermDiffersFromTitle`, `#buildsContext` |
| C3 | passed | `ApisixSagaHandlerTest`; Lua "@context: public form below any named API of the dataset only (D1)" |
| C8 | code read only | `DataSetAssemblerTest`, `NgsiLdContextServiceTest#linksBelowNamedApi`, `#noLinksWithoutNamedApiUrl` |
| C10 | passed | `NgsiLdContextControllerTest`. Deny route: civitas-core-deployment#397 (V-4) |

Earlier findings: F-6, H-13, R-7, V-2, V-3, W-3, W-4 fixed. R-50 built (D1). V-1 decided (Q23 A),
moved to #2547. V-4 done in civitas-core-deployment#397 (not checked here). W-5 still open.

Probe results: `context_of` returns a URL only for the exact configured ID. It returns nil for
`%3A` instead of `:`, a type in lower case, a NUL suffix, the type with the URN of another Data
structure, a core-term type with our URN, `..%2F` or `/..`, an ID of 100 000 characters, a type
longer than 63 characters. `parse_path` gives 400 for `%3A`. A very long path stops at nginx
(414). portal-backend parses with `NgsiLdContextId.parse`; `CoreUrn.PATTERN` has no catastrophic
backtracking. A non-open Dataset gives 401/403 in OPA; a URN of another Dataset gives 404.

##### Findings

**X-5 · Low · D9 and the Javadoc give `name` as a core term, but `name` is not in the core context v1.9**
Steps: compare D9 and the class Javadoc of `NgsiLdContextService` with
`ngsi-ld-core-terms-v1.9.txt` and the Scorpio 6.0.1 copy (`V20250913.1__corecontext19.sql`).
· Expected: the texts name only real core terms. · Actual: `name` is in neither list, so it gets
its own term `<logical URN>#name`. The behaviour is correct; only the texts are wrong.

**X-6 · Low · The platform list of core terms differs from the core context of Scorpio 6.0.1**
Steps: compare the keys of `V20250913.1__corecontext19.sql` (203 terms) with
`ngsi-ld-core-terms-v1.9.txt` (209 terms).
· Expected: one list, or a known and written difference. · Actual: the platform list has 6 more
terms: `EntityMap`, `entityMapLifetime`, `jsonldContext`, `lastN`, `ngsildConformance`,
`splitEntities`. An attribute with one of these names gets no own term; Scorpio expands it into
the default namespace, a client with the official v1.9 context into the `ngsi-ld:` IRI. Rare, no
effect on the Dataset boundary.

**X-7 · Low · The smoke test does not cover AC-4 through the named API or D9**
Steps: read `dev-environment/ngsi-ld/smoke-test.sh`, sections 2 and 5.
· Expected (11.10): "Draft version → 404 at `jsonldContexts` too", and a D9 check.
· Actual: no Draft check through the named API; no check that a core-term entity type gives 400,
that a core-term attribute (`status`, `location` of the smoke Data structure) keeps its core IRI,
or that a member-name attribute fails the release. AC-12 "logged in → 403" is only in Rego.

**W-5 · Low** (Run 6): still open, unchanged.

##### Missed edge cases (candidates for `/refine-spec`)

- The reference list of core terms (X-6), and the rule for a name that only one list defines.
- A sink saved before D9 with a core-term entity type now fails at release (fail closed). The Data
  Architect must rename the type; write this down.
- `NgsiLdSinkStage.parseSpec` (NiFi stage) does not check the entity type against the core terms.
  portal-backend, APISIX and PRUNE check it. Defence in depth only.

##### Security check

- Permissions: read `@context` allowed (READ, anonymous on open data) and blocked (anonymous on not
  open: 401; no READ: 403; other Dataset, URN alone, other type, core-term type: 404) — passed.
- Input: `parse_path` and exact index lookup in the plugin; `NgsiLdContextId.parse` in
  portal-backend; entity type pattern and core-term check at save; member names at release — passed.
- Errors and logs: the new messages name only the rejected name — passed.
- Defaults: no new option — passed.
- Secrets and URLs: none — passed.
- TR-03187: W-1, W-3, W-12 met; W-16 not changed; AR-16 in civitas-core-deployment#397.

##### Recommendation

*Status 2026-10-21: X-5, X-6 (D9, fail closed), X-7 and W-5 fixed, see section 12, #2542; to
verify.*

Ready for review: **yes**. No Critical, High or Medium finding is open. X-5 is a text correction;
X-6 needs a decision (`/refine-spec`) or a written limit; add the checks of X-7 and run the smoke
test before the merge. The security review of the whole feature (11.7) is still required in the
MR.

#### civitas-core-platform#2547

Probe (throwaway, `/tmp/v2547-probe/probe.lua`): `rules.prepare_subscription` and
`rules.subscription_context` with attack bodies.

| AC | Result | Evidence |
|---|---|---|
| AC-24 | passed (unit) | Lua "create: the plugin sets the ID with dataset and owner (AC-24)" |
| AC-25 | passed (unit) | Lua "access: own, foreign and other-dataset subscription IDs" |
| AC-26 | passed (unit) | Lua "list: owner sees own, manager sees dataset …" |
| AC-27 | passed (unit, OPA) | as AC-25; Rego `test_ngsi_ld_reader_cannot_write_or_manage` |
| AC-28 | passed (unit) | Lua "create: entities are limited to the dataset (AC-28)"; probe: `A\|B`, `A,B`, full IRI type, two types → 400 |
| AC-29 | passed (unit) | Lua "create: target outside the allowlist or private is blocked" |
| AC-30 | passed (unit) | Lua target cases, "resolved target addresses"; probe: PATCH to `http://10.0.0.5/` → 403 |
| AC-31 | passed (unit) | Lua "anonymous: expiresAt missing or too late is capped" |
| AC-32 | passed (OPA) | Rego `test_anonymous_not_open_ngsi_ld_subscription_denied` |
| AC-44 | code read only | no count, lock or shared dict left (`grep`). Smoke 8b not run |
| AC-55 | code read only (configuration path passed) | `ApisixSagaHandlerTest#shouldWriteSubscriptionsEnabledPerRoute`, `#shouldWriteSubscriptionsEnabledOnUpdate`, `DataSetServiceTest#subscriptionsEnabledOffByDefault`, `#rejectsSubscriptionsEnabledOnOtherStandard`, `DatasetPoolServiceTest`. The plugin gate has no automated test (X-3) |
| AC-56 | passed (unit), E2E not run | `NgsiLdSagaHandlerTest#releaseWithSubscriptionsOffPausesTheActiveSubscriptionsOfTheDataset`, `#pausesAndNeverResumesWhileSubscriptionsAreOff`, `#releaseWithSubscriptionsOnChangesNoSubscription`; `AuthzClientTest#subscriptionsEnabledIsFalseWhenAbsentOrNotABoolean` |
| Q23 contract (plugin ↔ patch) | failed | X-1, X-2. Lua "context of a subscription: one document for request and notification (Q23)" passes |

Q23 contract, read against the patch: body `jsonldContext` = public URL, no body `@context`,
`Link` = internal URL (none for the core context), `Content-Type: application/json`, and each
PATCH of the plugin resends the context — all met. The patch keeps `jsonldContext`, does not load
it, sets the notification `Link` from it on create, PATCH and reload; `GET /subscriptions/{id}`
returns the public URL. The `@context` member of `application/ld+json` notifications: code read
only (the patch does not change `generateNotification`). PATCH requests of the config adapter do
not keep the contract (X-1).

Earlier findings: W-1 and W-2 fixed. V-1 built on the plugin side, end to end still open (X-1,
X-4). Still open from Run 4: R-20 (resolver detail in the 403 body, `rules.lua:2664`), R-29
(allowlist text in `NgsiLdConfiguration.java:32`), R-31 (dev seed without
`DATASET_SUBSCRIPTION_MANAGE`), R-49 (not built), R-23 (no test of the handlers). R-14 and R-19:
the scan for the count is gone with R-46; the list scan stays.

##### Findings

**X-1 · High · Platform PATCHes (pause, resume) reset the compaction context of a subscription to the core context**
Steps: read `ScorpioClient.patchSubscription` (config-adapter-ngsild, line 93) and
`Subscriptions.pausePatch` / `resumePatch`; read `scorpio/patches/README.md`: "A PATCH without a
context replaces the stored compaction context with the core context"; follow unrelease (PAUSE) →
release → RECONCILE (RESUME), and the R-43 PATCH in PROVISION.
· Expected (Q23: "each PATCH resends the context"): after a pause and a resume, notifications
compact with the `@context` of the entity type.
· Actual: the adapter sends `application/json` without `Link`. After each platform pause or resume,
notifications compact with the core context: names arrive as expanded IRIs, while `Link` still
announces the public context. Affects AC-34, AC-35, AC-56. The patch test
`patchSetsTheLinkHeaderOfTheStoredJsonldContext` does not check the compaction context; smoke 11b
checks only `isActive`.
Fix proposal: the adapter sends `Link` = internal URL of the stored `jsonldContext`, or the patch
keeps the stored context on a PATCH without context. Code read only.

**X-2 · Medium · The slug part of a client `jsonldContext` is not checked: header injection into the notification `Link`**
Steps: `POST /subscriptions` (READ, or anonymous on open data) with
`"jsonldContext":"<public base>/x>, <https:evil.example/ngsi-ld/v1/jsonldContexts/<own context ID>"`.
· Expected: only `<public base>/<slug of a named API>/ngsi-ld/v1/jsonldContexts/<ID>` (W-12).
· Actual (probe): `context_internal` accepts any slug that matches `[^/?#]+`, and
`subscription_context` keeps the client string. Accepted: `x>, <https:evil.example`,
`x>; rel=preload`, CR LF, space, `"`, `..`, `%2e%2e`. The patched Scorpio formats the value into
`<%s>; rel="http://www.w3.org/ns/json-ld#context"; …`, so the notification `Link` holds a second
`rel=context` link to a foreign host. No SSRF (the broker does not load the URL); the Dataset
boundary holds.
Fix proposal: accept only the slug pattern of named APIs, or always write the public URL of the
request slug.

**X-3 · Low · Test gaps for AC-55 and AC-56**
· Actual: no automated test of the plugin gate (`subscriptions_enabled` in `create_subscription`
and PATCH; R-23). The smoke test does not check an anonymous create on open data with the switch
off, a PATCH with the switch off, the AC-56 flow, or a notification after a resume (X-1).

**X-4 · Medium · The plugin side of Q23 needs the patched Scorpio, but the dev environment of `feat/ngsi-ld-lean` builds the unpatched one**
Steps: compare `dev-environment/ngsi-ld/docker-compose.yml` in the two worktrees.
· Actual: the lean tree builds `./scorpio` (`civitas/scorpio-aio-kafka:6.0.1`, unpatched); only the
q22 worktree builds `../../scorpio` (`civitas/scorpio:6.0.1-patch1`). With the lean tree, smoke
section 8 fails. Merge #2547 only together with the image and the compose change, then run the
smoke test.

##### Missed edge cases (candidates for `/refine-spec`)

- Two NGSI-LD APIs, one switch on, one off: subscriptions stay active; the API that is off allows
  GET and DELETE, not PATCH. AC-56 holds only when all APIs are off (section 12 says it, the AC
  does not).
- `jsonldContext` holds the slug of the API used at create. A renamed or removed named API gives
  receivers a URL that answers 404.
- authz-repository without `subscriptionsEnabled`: RECONCILE pauses all subscriptions on each run
  (fail secure). "Deploy together" is only in section 12.
- One subscription for each entity type: a create without `entities` on a Dataset with several
  types gets 400. Documented in 12, not in 5.
- A route without `subscriptions_enabled` after the upgrade means "off" until the next route
  update. Secure, but not in the operator notes.

##### Security check

- Permissions: owner, manager, anonymous allowed and blocked in Lua and Rego. Switch off: 403 for
  create and PATCH by code read, no automated test (X-3). Bypass attempts: PATCH (blocked), PUT and
  HEAD (405), method-override headers (no effect), trailing slash and case variants (404), `;` and
  `%` (400), `/temporal/subscriptions` (404), no batch endpoints. Another route of the same
  Dataset with the switch on: allowed by design.
- Input: type patterns and several types: 400. Foreign or internal `jsonldContext`: 400. Finding
  X-2.
- Errors and logs: generic 403; the adapter logs counts and masked IDs. R-20 still open.
- Defaults: the switch is off in the database, DTO, plugin schema and authz-repository; a missing
  field gives false — passed.
- Secrets and URLs: none — passed.
- TR-03187: W-1, W-3 met; W-12 X-2; W-16 unchanged, the patched broker loads no client URL; AR-16
  in civitas-core-deployment.
- Secure Development Guide, section 4: authorization change and a patch of a third-party component
  (Scorpio): involve the security team in the MR.

##### Recommendation

*Status 2026-10-21: X-1, X-2, X-3 fixed; X-4: precondition check in the smoke test and merge
order, the patched image comes with `feat/ngsild-release-images`; R-20, R-29, R-31 (seed) fixed;
see section 12, #2547; to verify with the patched Scorpio.*

Ready for review: **no**. X-1 (High) breaks the Q23 contract after every platform pause or
resume. Fix X-1 and X-2, merge only with the patched Scorpio image and the compose change (X-4),
extend the smoke test (X-3), then run `/verify` again.

### Run 6 — civitas-core-platform#2542 (D8) and #2547 (R-46) (2026-10-20)

**Date:** 2026-10-20 · **Commit:** `d11e75ae` + working tree (not committed) · **Checked by:**
Claude Opus 5.5 (sub-agent) for linneweber@kernblick.de

Scope: the changes since Run 5. #2542: D8 / V-2 (one `@context` for each entity type, ID
`<Data structure version URN>:<entity type>`), V-3 (new tests). #2547: R-46 (no number limit for
anonymous subscriptions, no lock, no shared dict). Read only; nothing changed except this
sub-section and the `phase` of #2542. V-1 (Q23) waits for a decision; V-4 is in
civitas-core-deployment and is not checked here.

**Tests run**

| Area | Result |
|---|---|
| ngsi-ld-guard Lua (`t/run.lua`, LuaJIT and cjson of OpenResty, outside APISIX) | 116 passed, 0 failed (117 after V-3, minus the removed count test). `luajit -bl` syntax check of `ngsi-ld-guard.lua` and `rules.lua`: OK |
| OPA (`opa test policy lib providers test data`) | 430/430 passed |
| config adapter (`mvn -o install -DskipITs -Drevision=1.0.2`, all modules) | BUILD SUCCESS, 0 failures. API 666, APISIX 187, NiFi 574, application 33, NGSI-LD 57, other modules as before |
| portal-backend (`mvn -o test`; integration tests need Docker, not run) | 1301 passed, 0 failures, 0 errors |
| nifi-extensions (`mvn -o test -pl nifi-ngsild-processors`) | not run: `nifi-nar-maven-plugin` 2.4.0 and `nifi-api` 2.9.0 are not in the offline repository. No NiFi code changed; the processor uses `Context URL` as an opaque string (`EntityMapper:108`) |
| Smoke test `dev-environment/ngsi-ld/smoke-test.sh` | not run: no Docker and no dev environment. `bash -n` of `smoke-test.sh` and `seed-routes.sh`: OK |

Probe (throwaway, `/tmp/verify-probe2/probe.lua`): loads the plugin with stubs for the I/O modules
and checks the schema with the api7 `jsonschema` library (patterns not checked), and attack IDs
against `rules.context_of`, `rules.context_internal` and `rules.parse_path`.

**#2542**

| AC / contract | Result | Evidence |
|---|---|---|
| AC-3 | code read only (rules and OPA passed) | Rego `test_anonymous_open_ngsi_ld_reads_allowed` (open data, anonymous), `test_anonymous_not_open_ngsi_ld_context_denied` (401, new), `endpoint_coverage_test` matrix (READ). Lua "GET jsonldContexts/{id}: only a context of an entity type of the dataset (V-3)". The handler `serve_context` cannot run here; smoke test not run |
| AC-4 | passed (internal endpoint), plugin path code read | `NgsiLdContextServiceTest#rejectsDraftVersion`, `#rejectsOldDraftPinOfAvailableVersion`; `serve_context` maps 404 to 404 (code read) |
| AC-12 (#2544) | passed (rules, OPA), handler code read | `test_path_query.lua` "only GET jsonldContexts/{id} is open"; Rego `test_ngsi_ld_unmapped_requests_denied` (POST, PUT, DELETE added), `test_ngsi_ld_unknown_rest_has_no_pattern` (`jsonldContexts/x/y`) |
| D8 context ID (parse, build) | passed | `NgsiLdContextIdTest` (3 tests); `NgsiLdContextServiceTest#rejectsInvalidId`. `parse` splits at the last colon: a CORE URN ends with `\d+.\d+.\d+`, an entity type matches `^[A-Za-z][A-Za-z0-9_]{0,62}$`, so the split is not ambiguous |
| C3 (plugin configuration) | passed | `ApisixSagaHandlerTest` (`context_url` = internal base + `<URN>:<type>`, `context_public_base` = API URL + `/v1/datasets/<id>`, no `max_anonymous_subscriptions`); Lua "@context: public form below any named API of the dataset only (D1)" |
| C8 (public path) | code read only | Links: `DataSetAssemblerTest#linksEachNgsiLdApiBelowItsOwnPath`, `NgsiLdContextServiceTest#linksBelowNamedApi`. Same ID in portal-backend links, config adapter (APISIX `context_url`, NiFi `Context URL`, `NgsiLdSinkStageTest`) and plugin index. `serve_context` code read |
| C9 (term IRIs) | passed with finding | `NgsiLdContextServiceTest#buildsContext`, `#entityTypeTermDiffersFromTitle`, `#sameIrisForAllVersions`. W-4 |
| C10 (internal endpoint) | passed | `NgsiLdContextControllerTest` (`Cache-Control: private`, 404). Deny route: V-4 (other repository) |
| V-3 | passed | The new Lua test and the new Rego test run and pass. Mutation by reading: the Lua test fails if `context_of` accepts the URN alone, another type or another Dataset |

Probe results for D8 (#2542): `context_of` gives the internal URL only for the exact configured
ID. These give nil: `%00` suffix, `%3A` instead of `:`, upper case, `<ID>:<type>` (type twice), the
URN alone, `../<ID>`, trailing `/`, leading space, `#x`, `?a=1`, new line. `context_internal`
rejects the public form with an encoded colon, with `..` segments, with `%2F..`, and the internal
form with an extra segment or without a type. `parse_path` rejects `;` and `%2F` (400). The plugin
never puts a client string into a URL: it compares the ID with its index and calls only the URL from
the configuration. No configuration without `context_internal_base` serves a context (nil), which
is fail closed. Two entity types with the same `context_url` (a configuration error) share one ID
(no effect on the boundary).

Old form `/v1/contexts/<URN>`: no use left in code, NiFi, frontend or `documentation`. It stays only
as the internal base, in tests that assert that the old public form is rejected, and in the stale
texts of W-3.

**#2547**

| AC | Result | Evidence |
|---|---|---|
| AC-24 | passed (unit) | `test_subscriptions.lua` "create: the plugin sets the ID with dataset and owner (AC-24)" |
| AC-25 | passed (unit) | "access: own, foreign and other-dataset subscription IDs (AC-25, AC-27)" |
| AC-26 | passed (unit) | "list: owner sees own, manager sees dataset, nobody sees other datasets (AC-26)" |
| AC-27 | passed (unit) | as AC-25; Rego `test_ngsi_ld_reader_cannot_write_or_manage` |
| AC-28 | passed (unit) | "create: entities are limited to the dataset (AC-28)" |
| AC-29 | passed (unit) | "create: target outside the allowlist or private is blocked (AC-29, AC-30)" |
| AC-30 | passed (unit) | as AC-29; "create and patch: resolved target addresses are checked"; `test_target_cases` (148 cases) |
| AC-31 | passed (unit), handler code read | "anonymous: expiresAt missing or too late is capped (AC-31)". `create_subscription` still calls the cap before the forward (code read); R-46 did not change it |
| AC-32 | passed (OPA) | Rego `test_anonymous_not_open_ngsi_ld_subscription_denied` (401) |
| AC-44 | code read only | No count, no lock, no shared dict access in any request path (`grep`: no `resty.lock`, `ngx.shared`, `unlock`, `count_anonymous`, `below_anonymous` left). Smoke test 8b (4 more anonymous creates, 201 each) not run |
| AC-55 | failed | W-1 |
| AC-56 | failed | W-1 |

R-46 checks (#2547): `each_subscription_page` is still used only by `fetch_all_subscriptions` (list
of owner and manager). Every error path of `create_subscription` returns through `deny`, with no
lock to release. The `log` phase is gone, and nothing else used it. The plugin schema has no
`additionalProperties = false` at the top level: an old route with
`max_anonymous_subscriptions: 100` passes `check_schema` (probe: `true`), so a rolling update does
not break existing routes; the old key has no effect and goes with the next `UPDATE_ROUTE`.
Config adapter, `application.properties`, `DEPLOYMENT.md`, READMEs, dev `docker-compose.yml`:
key removed. Left over: W-2.

V-1 (Q23): no change. The context URL is now `…/jsonldContexts/<URN>:<type>`, but Scorpio still
replaces `jsonldContext` with its own URL. Still open.

#### Findings

**W-1 · High · "Enable subscriptions" (AC-55, AC-56) is not built, but R-46 relies on it**
*Status 2026-10-20: the user decided to build the switch (R-43); see section 12, #2547.*
Steps: search the plugin, the config adapter, portal-backend and the frontend for the switch
(`grep -i 'enable.?subscriptions|subscriptions.?enabled'`); read section 12, #2547, R-46, "Still in
place". · Expected: each named NGSI-LD API has "Enable subscriptions", off by default; with it off,
`POST /subscriptions` gives 403, also for anonymous clients of open data (AC-55); switching it off
stops the notifications of existing subscriptions (AC-56). Q18 removed the number limit because
this switch "already limits where subscriptions exist" (Decision log 2026-10-19). · Actual: the
switch does not exist anywhere (R-43 in Run 4 is still open). The section 12 note "Still in place:
… 'Enable subscriptions' (off by default, AC-55)" is not correct. With R-46, an open Dataset whose
named API has a non-empty allowlist now accepts any number of anonymous subscriptions (each lives at
most 1 h), and the Data Owner cannot switch subscriptions off for one API. Only the empty allowlist
(the default) and the rate limit of the Operator limit it. No Dataset boundary is broken. Code
read. #2547, `apisix-plugins/ngsi-ld-guard/apisix/plugins/ngsi-ld-guard.lua:993`
(`create_subscription`)

**W-2 · Low · The dev APISIX configuration still declares the shared dict of the removed lock**
*Status 2026-10-20: fixed (the shared dict and its comment are removed from
`dev-environment/apisix/apisix_conf/config.yaml`).*
Steps: `grep -rn ngsi-ld-guard-locks`. · Expected (R-46, section 8): the plugin needs no shared dict;
nothing declares it. · Actual: `dev-environment/apisix/apisix_conf/config.yaml:24-27` still has
`custom_lua_shared_dict: ngsi-ld-guard-locks: 1m` with the comment "counts and creates anonymous
subscriptions one at a time … Without it the plugin rejects anonymous subscriptions". No effect on
the function; the comment is wrong. #2547

**W-3 · Low · Stale texts of the context URL (without `:<entity type>`)**
*Status 2026-10-20: fixed (section 12, #2542, "Fixes after verification Run 6").*
Steps: compare the texts with D8. · Expected: `<URN>:<entity type>` everywhere. · Actual:
`NgsiLdGuardConfig.java:28,35` (Javadoc: `<context_internal_base>/<element URN>`,
`…/jsonldContexts/<element URN>`); `config-adapter-apisix/README.md:84,88` (same);
`dev-environment/README.md:229` (`…/jsonldContexts/{elementUrn}`); `NamedApiOutputDTO.java:79`
(OpenAPI example of `href` without the type, goes into the public API description);
`providers/frost_server.rego:252` and `data/backends/frost_server/data.json:10` (comment
`jsonldContexts/{urn}`); `portal-frontend/src/utils/namedApis.test.ts:246` (fixture with the old
`/v1/contexts/` form, opaque, no effect). #2542

**W-4 · Medium · Terms that the core context also defines do not get `<logical URN>#<term>` (C9)**
*Status 2026-10-20: fixed with D9 (Decision log; C9; section 12, #2542).*
Steps: build the context of a Data structure with the attribute `status`, `description`, `title`,
`data`, `location` or `value`, or with an entity type such as `Feature`, `Point`, `Date` or
`Subscription`. · Expected (C9, D8): "`<logical Data structure URN>#<term>` for the entity type and
each attribute". · Actual: the document is `[ {terms}, <core context v1.9> ]`. The core context
comes last and defines these names itself (Scorpio 6.0.1 source,
`V20250913.1__corecontext19.sql`: `"status": "ngsi-ld:status"`, `"description"` and `"title"` →
`http://purl.org/dc/terms/…`, `"value": "ngsi-ld:hasValue"`, `"Feature": "geojson:Feature"`, …). In a
context array the later definition wins, so the own term has no effect for these names. Same cause
as V-2, for explicit terms. Effects: the IRI of such an attribute is the same in all Data
structures (`location` is correct so; `status` of ParkingSpot is not what C9 says); an attribute
named `value` expands to `ngsi-ld:hasValue`, which the broker reads as the value member. The
Dataset boundary is not affected (Dataset in the ID). Not new with D8, but D8 and C9 state the
contrary. Code read; no JSON-LD processor on this machine. Candidate for `/refine-spec` (reserve
the core terms in the Data structure, or write the known limit into C9). #2542,
`portal-backend/src/main/java/de/civitascore/portal/service/NgsiLdContextService.java:170-181`

**W-5 · Low · `NgsiLdContextId.of` does not check its parts**
Steps: read `NgsiLdContextId.of` and `NgsiLdSinks.from`. · Expected: one rule to build and parse the
ID. · Actual: `parse` checks the URN (`CoreUrn.isValid`) and the type; `of` joins any strings, and
`NgsiLdSinks.from` checks only the entity type, not that `element` is a CORE URN. An `element` with
`/`, `?` or `#` (from portal data) would give a `context_url` that portal-backend answers with 404;
the plugin then accepts the URL in `@context` but does not serve it (probe: an ID with `/` gets no
`context_ids` entry). No effect on the boundary or SSRF: the value comes from portal-backend, not
from a client. #2542,
`config-adapter/config-adapter-api/src/main/java/de/civitascore/configadapter/model/dataset/NgsiLdContextId.java:36`

#### Missed edge cases (candidates for `/refine-spec`)

- Attribute and entity type names that the NGSI-LD core context defines (W-4): reserve them, or
  accept and document the core IRI.
- A client sends a context URL with a percent-encoded colon (`%3A`) in the `@context` member:
  rejected with 400, because the plugin compares strings. Correct for the closed world, but not
  written down.
- `GET …/jsonldContexts/{id}` loads the document from portal-backend for every request, without a
  cache in the plugin. Anonymous clients of open data can make every request reach portal-backend
  and the model registry; only the rate limit of the Operator limits it.
- Rolling update: routes that still carry `max_anonymous_subscriptions` pass the schema; write
  down that the key is ignored until the next route update.

#### Security check

- Permissions: row "read `@context`" — allowed (READ; anonymous on open data) and blocked
  (anonymous on a not open Dataset: new Rego test, 401; ID of another Dataset or the URN alone: new
  Lua test, 404). Row "create anonymous subscription": anonymous on a private Dataset blocked
  (Rego). The switch of AC-55 does not exist (W-1).
- Input: the context ID is checked by `parse_path` (`%`, `;`, control characters) and then only
  compared with the configuration; portal-backend parses it with `NgsiLdContextId.parse` (404 for
  every invalid ID). No client string goes into a URL. Passed; W-5 is a consistency point.
- Errors and logs: no new log line; R-46 removed log lines. Generic problem details. Passed.
- Defaults: R-46 removes a limit; the remaining secure defaults (allowlist empty, 1 h lifetime,
  `resolve_targets` true) stay. The default "subscriptions off" of section 7 is missing (W-1).
- Secrets and URLs: no secret; the ID in the URL is metadata. Passed.
- TR-03187 (11.10: W-1, W-3, W-12, W-16, AR-16): W-1 and W-3 met by OPA READ and the ID check;
  W-12 met for paths and context URLs; W-16 unchanged (no rewrite of notification targets); AR-16 in
  civitas-core-deployment (V-4).
- Section 4 of the Secure Development Guide: authorization and the limits of anonymous access
  changed (R-46). Involve the security team in the MR, with W-1.

#### Recommendation

#2542: ready for review: yes — no Critical and no High finding. Fix W-3 and W-5 at small cost;
decide W-4 with `/refine-spec`. Run the smoke test before the merge.

#2547: ready for review: no — W-1 (High). Build R-43 ("Enable subscriptions", AC-55, AC-56) or
put the number limit back until it exists, and correct the R-46 note in section 12. Fix W-2. Then
run `/verify` again.

### Run 5 — civitas-core-platform#2542, design 11.10 (2026-10-19)

**Date:** 2026-10-19 · **Commit:** `d11e75aed` + working tree (not committed) · **Checked by:**
Claude Opus 5.5 (sub-agent) for linneweber@kernblick.de

Scope: D1, D2, D7 of 11.10 and the AC-12 change of #2544, as built in the working tree. Read only;
nothing changed except this sub-section and the `phase` of #2542.

**Tests run**

| Area | Result |
|---|---|
| ngsi-ld-guard Lua (`t/run.lua`, LuaJIT and cjson of OpenResty, outside APISIX) | 116 passed, 0 failed |
| OPA (`opa test policy lib providers test data`, 1.4.2) | 429 passed |
| portal-backend (`mvn test`; integration tests need Docker, not run) | 1300 test cases, 0 failures, 0 errors |
| config-adapter (`mvn test -pl config-adapter-apisix -am`) | BUILD SUCCESS; APISIX module 188 passed |
| Smoke test `dev-environment/ngsi-ld/smoke-test.sh`, APISIX deny route | not run: no Docker and no dev environment on this machine |

Probes (throwaway, outside the repository): `/tmp/verify-probe/probe.lua` (attack inputs against
`rules.context_internal`, `parse_path`, `classify`, `check_link_header`, `internal_contexts`) and
`/tmp/verify-rego/probe_test.rego` (OPA decisions for `jsonldContexts`, anonymous and logged in,
open and not open Dataset).

| AC | Result | Evidence |
|---|---|---|
| AC-3 | code read only (parts passed) | READ needed: Rego `test_ngsi_ld_endpoints_require_their_permissions`, `test_ngsi_ld_denied_for_other_dataset`, `test_anonymous_open_ngsi_ld_reads_allowed`; probe: anonymous on a not open Dataset 401, logged in without READ 403, logged in on open data 200 (open_data). Unchanged document: `NgsiLdContextServiceTest#sameIrisForAllVersions`. The plugin handler `serve_context` (own URN → internal document, `application/ld+json`, `private`) cannot run here: code read; smoke test not run. V-2, V-3 |
| AC-4 | passed (internal endpoint), plugin path code read | `NgsiLdContextServiceTest#rejectsDraftVersion`, `#rejectsUnknownVersion`; `serve_context` maps 404 of the internal endpoint to 404 (code read) |
| AC-12 (#2544) | passed (rules), handler code read | `test_path_query.lua` "only GET jsonldContexts/{urn} is open"; Rego `test_ngsi_ld_unmapped_requests_denied`, `test_anonymous_blocked_ngsi_ld_endpoints_401`. Probe: collection, `a/b`, HEAD, POST, DELETE → OPA 401 anonymous / 403 logged in, plugin 403; URN of another Dataset → `idx.urns` has no entry → 404 (`serve_context`, code read) |
| R-7 fixed (Run 4) | passed | Probe: subscription body with the public context URL in `notification.endpoint.uri` and `description` → only `@context` changes; `jsonldContext` is rewritten in `prepare_subscription` (`test_subscriptions.lua`). Code read of every body path: `write_entity`, `batch` (with and without errors), `query_post`, `temporal_query_post`, `create_subscription`, subscription PATCH: each calls `internal_contexts`; `set_body` and `forward_filtered` do no plain replace any more. No path sends a public context URL to Scorpio where it needs the internal one (Link header: `check_link_header` gives the internal form) |
| D2 (C9) | passed, with finding | `NgsiLdContextServiceTest#sameIrisForAllVersions` (no `http`, no version in the document). V-2 |
| D7 deny route | code read only | `seed-routes.sh` step 5; reasoning below. V-4 |
| Links (one per element and type, below the named API, no link without URL) | passed | `DataSetAssemblerTest#linksEachNgsiLdApiBelowItsOwnPath`, `NgsiLdContextServiceTest#typesOnlyOnce`, `#noLinksWithoutNamedApiUrl`. `previewUrl` = `dataSet.publicUrl` = `apisix.api.public.url` + `/v1/datasets/<id>` (`ApisixSagaHandler:170`), the same value as `context_public_base` (`NgsiLdGuardConfig`, both with `stripTrailingSlash`): links and plugin agree. The fallback `civitas.api.base-url` applies only while `publicUrl` is null, so before the first release, when no route exists |

**Context URL acceptance (probe, `rules.context_internal`)**: accepted: own slug, any other slug
string; core context; internal form. Rejected (nil → 400): other Dataset (also a Dataset ID that
starts with the own ID), empty slug, double slash, trailing slash, query, fragment, `URN` in upper
case, encoded URN, `JSONLDCONTEXTS`, `http` instead of `https`, host in upper case, the old
`/v1/contexts/` public form, internal form of a foreign URN, internal `../`. The slug part also
accepts `..`, `;`, `%2F`, a space and a new line. No effect: the result is always the internal URL
from the configuration, never a string of the client.

**D7, code read**: nginx `$uri` is decoded and normalized (`%63`, `%2F`, `//`, `/./`) before the
APISIX router matches it, and `proxy-rewrite` sends the same normalized URI upstream; the deny route
`/v1/contexts/*` has no host and all methods, so these variants and every Host header get 404.
`/V1/contexts/x` matches no route. `/v1/contexts` (no slash) goes to portal-backend: no handler
(`@GetMapping("/{urn}")`), 404. `/v1/contexts;x/urn` passes the router through `/v1/*`, but the
default Spring Security `StrictHttpFirewall` (no custom firewall in portal-backend) rejects `;`.
`/contexts/**` was a permit path before this change; no other controller uses `/contexts`. The
portal BFF (`src/app/api/[...path]/route.ts`) goes through APISIX, so the deny route covers it too.

#### Findings

**V-1 · Medium · Notifications carry the internal `@context` URL to external receivers**
Steps: a client creates a subscription on P with `@context` or `jsonldContext` set to the public
context URL (or gets the default context of the type). The plugin rewrites it to
`http://civitas-portal-backend:8089/v1/contexts/<URN>` and Scorpio stores it. · Expected: the
receiver gets a context URL it can load, and no internal host name (Secure Development Guide 3,
"no information about internal components"). · Actual: Scorpio sends the notifications directly to
the target, not through the plugin, so `to_public` never runs; the notification `@context` member or
Link header holds the internal URL. The receiver cannot load it, and it learns the internal service
name and port. Not new with this change (the old plain replace did the same), but D1 and the flow of
11.10 do not cover notifications. Missed edge case. Code read (Scorpio behaviour for
`jsonldContext` from GS CIM 009, not run). #2542, #2547

*Status 2026-10-20: decided — option A (Q23, Decision log). Scorpio patch in the image build
(civitas-core-deployment#397 section, branch `feat/ngsild-release-images`); plugin side built in
#2547 (section 12, "Q23"). To verify together with the patched Scorpio.* Correction after a read
of the Scorpio 6.0.1 source
(`SubscriptionService.createSubscription`, `SubscriptionTools.generateNotification`): Scorpio does
not send the URL it got. It loads the context, stores it as an implicit context and sets
`jsonldContext` of the subscription to `<scorpio.gateway.url>/ngsi-ld/v1/jsonldContexts/<Scorpio
context ID>`. The notification (`Link` header, or `@context` for `application/ld+json`) and
`GET /subscriptions/{id}` show this URL. The default of `scorpio.gateway.url` is
`http://localhost:9090`; the plugin does not serve these IDs (404). Thus the receiver also cannot
load the context, and the client sees a different URL than the one it sent. Requirement of the
user (2026-10-20): **the context URL must be the same in both directions**: the public URL that
the client uses (`…/jsonldContexts/<URN>:<type>`) is also the URL in the notification and in the
subscription. The plugin cannot do this: notifications do not go through APISIX, and Scorpio
replaces the URL. See Q23.

**V-2 · Medium · The effective `@vocab` is the NGSI-LD default context, not the logical URN (C9)**
Steps: build the context of a version whose entity type (sink `entityType`) differs from the model
`title`, or whose properties cannot be resolved. · Expected (C9): every term, also through
`@vocab`, expands to `<logical URN>#<term>`. · Actual: the document is
`"@context": [ {"@vocab": "<logical URN>#", …terms}, "<core context v1.9>" ]`. The core context
v1.9 has `"@vocab": "https://uri.etsi.org/ngsi-ld/default-context/"` (loaded 2026-10-19). In a
JSON-LD context array the later context replaces `@vocab`, so every term that is not in the term
list expands to the default context. The entity type is in the term list only when it is equal to
the model `title`; `entityType` is free input of the sink. Then two Data structures with the same
type name get one type IRI, which D2 rejected. The Dataset boundary is not affected (Dataset in the
ID). Not new (order of the array existed), but C9 now states the contrary. Code read; no JSON-LD
processor on this machine. #2542

*Status 2026-10-20: fixed with D8 (Decision log; section 12, #2542). The core context v1.9 was
loaded again: it is `@protected` and has `"@vocab": "https://uri.etsi.org/ngsi-ld/default-context/"`,
so the order cannot change. Each entity type now has its own context with an explicit type term.*

**V-3 · Low · Missing allowed and blocked tests for the new boundary rule**
Steps: look for tests of 11.10 "Test approach", AC-3. · Expected: plugin unit tests for own URN,
foreign URN and unknown URN; Rego test "anonymous on a not open Dataset" for
`GET jsonldContexts/{urn}`. · Actual: the Lua tests check only `classify`; no test asserts the
content of `idx.urns` or the 404 of `serve_context` for the URN of another Dataset. No Rego test for
the anonymous request on a not open Dataset. The behaviour is correct: probes give
`served=false` for a foreign URN and OPA 401 `missing_user_context` for the anonymous request. The
smoke test covers both but did not run. Proved by probe. #2542

*Status 2026-10-20: fixed (section 12, #2542, "Fixes after verification Run 5").*

**V-4 · Low · Deny route: the Helm routes differ from the dev environment (handover to civitas-core-deployment#397)**
Steps: compare `seed-routes.sh` with `civitas-core-deployment/components/portal/apisix-routes.yaml`.
· Expected: the deny route blocks `/v1/contexts/*` on every host. · Actual: the deployment has three
`/v1/*` routes to portal-backend: one without host (priority 1), two with the `portal` and
`management` hosts (priority 10). The dev deny route has priority 10, the same as these. It wins only
because the APISIX radix tree tries the longer path first. The deployment has no deny route and no
portal-backend NetworkPolicy yet (#397). Recommendation for #397: no host on the deny route, a
priority above 10, and a Helm template test. Code read. civitas-core-deployment#397

*Status 2026-10-20: done in civitas-core-deployment, branch `feat/397-scorpio-ngsild` (not
committed; section 12, #397, deviation 6 and item V-4). Correction of the recommendation: a deny
route without a host is not sufficient. `radixtree_host_uri` tries the routes with a host first, so
the `/v1/*` routes on `portal.` and `management.` would win. The branch has three deny routes for
`/v1/contexts/*`, priority 100, `fault-injection` 404: one without a host, one for `portal.`, one
for `management.`. They are always on, also with NGSI-LD off. The NetworkPolicy of portal-backend
(ingress from APISIX only) is already on `develop` (`components/portal/networkpolicies.yaml`). Test:
`tests/test_environments_config.py::test_internal_context_endpoint_is_denied_on_public_hosts`
with the helper `_assert_contexts_denied_on_public_hosts`: each public route that can send
`/v1/contexts/*` to portal-backend needs a deny route on its host with a higher priority. A
mutation (no `management` deny route, or priority 10) makes it fail. The dev deny route
(`seed-routes.sh`, priority 10) is not changed: the dev routes have no host.*

#### Missed edge cases (candidates for `/refine-spec`)

- Notifications of a subscription and their `@context` (V-1): which context URL does a receiver
  get, and must it load it without a token?
- Effective `@vocab` and terms that the Data structure does not define (V-2); entity type name
  different from the model title.
- Section 8, "One value, several consumers", still says that the public API base URL goes to
  portal-backend for the context IRIs. Since D2 it does not; it is used only for `previewUrl` before
  the first release.

#### Security check

- Permissions: row "read `@context`" — allowed (READ, anonymous on open data) and blocked (other
  Dataset) have Rego tests; anonymous on a not open Dataset only by probe (V-3). Plugin: a URN of
  another Dataset gets 404 (probe and code read). The plugin calls only URLs from its configuration:
  no SSRF through the URN (probe). Credentials of the client do not go to portal-backend.
- Input: path checked by `parse_path` (`%`, `\`, `;`, control characters, empty and dot segments
  rejected) and `classify` before any lookup; context URLs checked against the configuration.
  Passed.
- Errors and logs: error bodies are generic problem details; the new log line in `serve_context`
  writes only the error of the HTTP client, no payload, no URL of the client. `deny` logs `sub` as
  before (not new). Notifications show an internal URL (V-1).
- Defaults: no new option. `apisix.ngsild.context.public.base` is removed; the public base comes
  from `apisix.api.public.url`. `Cache-Control: private, max-age=86400` on both endpoints: correct
  also for open data (no shared cache keeps the document after open data ends). Passed.
- Secrets and URLs: no secret in the code; the URN in the URL is metadata. Passed.
- TR-03187 (11.10: W-1, W-3, W-12, W-16, AR-16): W-1, W-3 met by OPA READ and the URN check;
  W-12 met for paths and context URLs; W-16 met for R-7 (no rewrite of notification targets); AR-16
  depends on the deny route and the NetworkPolicy of #397 (code read, V-4). *2026-10-20: both are
  in place in the #397 branch (deny routes) and on `develop` (NetworkPolicy); see V-4.*

#### Recommendation

Ready for review: yes — no Critical and no High finding. Before the merge: run the smoke test
(D1, AC-3, AC-12, D7) in the dev environment, and decide V-1 and V-2 (fix or record as known
limits). Security review is still required (11.7): new public path and a change of the context
access.

### Run 4 — review of the whole branch (2026-10-19), open todos

Six parallel reviews of `origin/develop...feat/ngsi-ld-lean` (3 commits), read only. No bypass of
the Dataset boundary found. Tests run: Lua 113/113 (luajit, outside APISIX), OPA 429/429,
config-adapter 1473/1473, frontend lint, vitest 3005/3005 (tsc: 40 errors only in files the
branch does not change). Not run: portal-backend, NiFi processors. "Code read" = not proved by a
run. IDs R-n are new; earlier IDs (F-, G-, H-) are not repeated.

**Tests after the rebase (2026-10-19)**

| Area | Result |
|---|---|
| config-adapter, all modules (`mvn install -DskipITs`, incl. CPD, Spotless) | 2343 passed |
| portal-backend (`mvn test`; integration tests compiled, not run: no Docker) | 1295 passed |
| model-forge-runtime | 469 passed, 66 skipped |
| nifi-ngsild-processors | 64 passed |
| ngsi-ld-guard Lua (`t/run.lua`, luajit outside APISIX) | 113 passed |
| OPA (`opa test`, 1.4.2) | 429 passed |
| portal-frontend: eslint, vitest | 0 errors, 3014 passed (25 skipped) |
| portal-frontend: tsc | 40 errors, all in files the branch does not change (as before) |

**Before the push**


- [x] R-1 · Rebase onto `develop` (17 commits behind). Conflicts: `NifiSagaHandler.java`,
  `DataSetSagaPublisher.java`, `payloadBuilderService.ts`. Port the several-Pipelines logic
  (`sinkPipelineCount`) to `prepare()`/`resolveSink()` with `artifacts`; delete the 2-argument
  `SinkResolutionContext` constructor, else every sink counts as one Pipeline and AC-46 breaks
  silently. Rewrite `NifiSagaHandlerTest`, `NgsiLdSinkStageTest`, `FlowDeploymentPlannerTest`,
  `NifiTestFixtures`, `DataSetSagaPublisherTest` to the `artifacts` payload. #2543, #2548
  → Done 2026-10-19: rebased onto `69d5f192f`; several-Pipelines logic ported to
  `prepare()`/`resolveSink()` with a `SagaInput` record (also removes a CPD duplicate); the
  2-argument `SinkResolutionContext` constructor is gone; NGSI-LD handler tests use `artifacts`.
- [x] R-2 · High · Migration version clash: develop has `V1_2_27__stamp_datasource_element.java`.
  Rename `V1_2_27__pipeline_data_sinks.sql` to `V1_2_28`, set `LATEST` (CI check fails today);
  take develop's `CoreUrnRekeyMigrationIntegrationTest`. Proved. #2543 → Done: `V1_2_28`,
  `check-migrations.mjs` OK. The message of the AC-46 commit still names V1_2_27 (R-4).
- [x] R-3 · After the merge `DataSetSagaPublisher.dataSinkUrns()` calls the removed
  `findByPipelineId` → `findByPipelinesId`; stub `dependencyUrns`/`artifactType` in the NGSI-LD
  publisher tests. #2543 → Done; the publisher tests pass without extra stubs.
- [x] R-4 · Commit messages: subjects ≤ 72 characters, issue reference, no "local only"/`.wip`
  path; `feat!` and `BREAKING CHANGE:` for `pipelineId` → `pipelineIds` and for the Mapping
  projection (H-12).
- [x] R-5 · Spec into the branch as `specs/epic-295-ngsi-ld-lean.md`, without links to `.wip`
  (concept, ADR draft, contract, deployment notes, PO notes go into the spec text).

**Findings**

- [ ] R-6 · High · `SubscriptionReconciler.java:77-111`: RECONCILE resumes paused subscriptions
  without a check of the current allowlist and of the NGSI-LD API. Unrelease, remove target X
  from the allowlist, release → within one interval X gets notifications again; also when the API
  was removed. Missed edge case. Code read. #2548
- [ ] R-7 · Medium · `ngsi-ld-guard.lua:1086` (`set_body` → `to_internal`), also `:347`: the
  context URL rewrite runs after the notification target check (SSRF). Allowlist
  `https://*.stadt-x.de/`, target `https://api.stadt-x.de/v1/contexts/x/hook` → broker gets
  `http://portal-backend:8080/v1/contexts/x/hook`. Also every client string with the public base is
  stored with the internal URL. Rewrite only `@context`/Link values, or check after the rewrite.
  Proved by probe. #2545, #2547 → Fixed 2026-10-19 with #2542 (only `@context`, `jsonldContext`,
  `Link`); to verify.
- [ ] R-8 · Medium · `DataSetService.java:478/581`, `PipelineClosureValidator.java:64`,
  `DataSinkService.java:511`: a Dataset with an NGSI-LD Data storage pinned to a DRAFT Data
  structure version can be released (no Pipelines → no closure check); the `@context` link then
  gives 404. Check an exact AVAILABLE pin on release. Code read. #2543
- [ ] R-9 · Medium · `PutNgsiLdEntity.java:372-387`: a 207 with an empty body or a body that is not
  JSON sends every record of the batch to success (silent data loss). Code read. #2543
- [ ] R-10 · Medium · `EntityMapper.java:89-97`: a record field `type` or `@context` is rejected as
  "not an attribute"; Data structures in Smart Data Models style send every record to the error
  sink. Code read. #2543
- [ ] R-11 · Medium · `PutNgsiLdEntity.java:319-332`: two records with the same entity ID in one
  batch; behaviour of Scorpio 6.0.1 unknown, both records routed the same way. Test live. #2543
- [ ] R-12 · Medium · `EntityCleanup.java:376-382`: UNPROVISION deletes history, then the entity;
  history that Scorpio writes later through Kafka can stay (AC-37, AC-38). Check after the delete.
  Code read. #2548
- [ ] R-13 · Medium · `ngsild-reconcile.bpmn`, `FlowableEngineFactory.java:34-41`: one process
  instance every 5 min (~105,000 a year), no Flowable history cleanup. #2548
- [ ] R-14 · Medium · `ngsi-ld-guard.lua:946-1000`, `:899`: anonymous subscription create reads
  the subscription list of the whole broker tenant (up to 100 × 1000) under the Dataset lock;
  `/attributes?details=true` sends one count query per type and per type and attribute. DoS;
  today only the Operator rate limit (G-8). Code read. #2544, #2547
- [ ] R-15 · Medium · `PipelineEditorProvider.tsx:745-757`, `:817-825`: a shared Data storage
  removed from two Pipelines in one Save All is deleted twice → false warning
  `header.sinkDeleteFailed`; no test for the deferred path. Code read. #2543
- [ ] R-16 · Medium · `PipelineEditorProvider.tsx:688-691`: when the update of a shared Data
  storage is skipped, the node does not get the new `configurationUrn`; the Pipeline is saved with
  an old `sinkRef`. Code read. #2543
- [ ] R-17 · Low · `put_ngsi_ld_entity.json:121-127` with `PutNgsiLdEntity.java:401-417`: NiFi
  framework retry plus own retry → about 66 attempts over hours, not "Max Retries 5" (F-15,
  `NgsiLdSinkStage` Javadoc). #2543
- [ ] R-18 · Low · Failed release: RECONCILE can resume subscriptions while the create saga runs;
  after a failure the route is gone and notifications go out for up to one interval. #2548
- [ ] R-19 · Low · `ngsi-ld-guard.lua:948`: the subscription scan stops after 100 pages without an
  error; above 100,000 subscriptions AC-44 fails open and `GET /subscriptions` misses entries.
  #2547
- [x] R-20 · Low · `rules.lua:2601`: the 403 detail contains the raw DNS resolver error with the
  cluster DNS address. #2547 → Fixed 2026-10-21: generic detail, the plugin logs the error.
- [ ] R-21 · Low · `ngsi-ld-guard.lua:192-194`, `:759`: denial log writes `sub` and the full URI
  without a mask (section 7). #2544
- [ ] R-22 · Low · `rules.lua:872`: sub-attributes of a normalized attribute are not validated
  (write-path parity, AC-6). Proved by probe. #2545
- [ ] R-23 · Low · No CI job runs `apisix-plugins/ngsi-ld-guard/t/run.lua`;
  `ngsi-ld-guard.lua` (I/O, lock, response filter, rewrites) has no automated test. #2544 →
  Partly done 2026-10-21: the CI job `test-ngsi-ld-guard` is in the branch
  `feat/ngsild-release-images` (Q22); `t/test_handlers.lua` loads the plugin with stubs and tests
  the switch gate (X-3). The response filter and the rewrites in the handlers still have no test.
- [ ] R-24 · Low · `PutNgsiLdEntity.java:364-365`: every 4xx except 408/429 sends the whole batch
  to failure without retry (wrong broker URL, 401/403 of a gateway). #2543
- [ ] R-25 · Low · `PutNgsiLdEntity.java:375-386`: per-entity errors of a 207 always go to
  failure, also transient ones. #2543
- [ ] R-26 · Low · `EntityMapper.java:33`, `NgsiLdIds`: IDs may contain `/ ? # % [ ]`; risky for
  clients that do not encode the path. #2543
- [ ] R-27 · Low · `PutNgsiLdEntity.java:299-315`: Attribute Types and Value Schemas are parsed
  on every `onTrigger`; move to `@OnScheduled`. `NgsiLdClient.java:517`: `readAllBytes()` without
  a limit. #2543
- [ ] R-28 · Low · `DataSinkAssembler.java:65`, `NgsiLdContextService.contextLinks`: one lazy load
  and one registry call per Data storage in list responses. #2543
- [x] R-29 · Low · `NgsiLdConfiguration.java:32`, `datasink.schema.json:175`: allowlist text says
  `*` matches characters in the host; E5 allows whole labels only. #2547 → Fixed 2026-10-21 (also
  the generated `datasink.ts`).
- [x] R-30 · Low · `DataSinkService.validateUniqueNgsiLdEntityType`: uniqueness only in the
  application, no database constraint; two saves at the same time can both pass (AC-49). #2543
  → Dropped 2026-10-19: several nodes of one type are allowed (D5); the check is removed, D6 replaces it.
- [ ] R-31 · Low · `DATASET_SUBSCRIPTION_MANAGE` uses operation MANAGE, which the authorization
  data model does not list (change in agent-context); `dev-environment/authz/seed-authz-role-permissions.sql`
  does not seed it. #2547 → Seed fixed 2026-10-21 (DataArchitect test role). Open: the operation
  MANAGE in the authorization data model (`civitas-core-v2/agent-context`, not this repository).
- [ ] R-32 · Low · `NgsiLdPanel.tsx:107`: duplicate allowlist entry ignored without a message,
  check is case-sensitive. `:151-156`, `:228-230`: errors not linked with `aria-describedby`.
  `AttributeManager.tsx:249`: label without `htmlFor`. #2543, #2547
- [ ] R-33 · Low · `dev-environment/ngsi-ld/scorpio/Dockerfile:5,15`: base images not pinned by
  digest; `dev-environment/apps/docker-compose.yml`: comment "off by default", but
  `CIVITAS_NGSILD_ENABLED` defaults to `true`. civitas-core-deployment#397
- [ ] R-34 · Low · Release-time text: develop plans every Pipeline before the first REST call
  (77723c173); a missing `nifi.ngsild.*` value stops all Pipelines of the saga. Correct "other
  pipelines are not affected" in `DEPLOYMENT.md`, `application.properties`,
  `NgsiLdPlatformConfig`. #2543
- [ ] R-35 · Tests named in this section that do not exist: `NgsiLdContextServiceTest#rejectsUnknownVersion`
  (AC-4). No test for AC-23. AC-30 (F-1), AC-37 (F-2) failed and AC-41 (H-1) fixed but not
  verified again.
- [ ] R-36 · Release notes: `pipelineId` → `pipelineIds`; 409 when a FROST or PostGIS Data storage
  that a Pipeline uses is deleted; PostGIS gets no unmapped source fields (H-12).

**Spec ahead of code (decisions of 2026-10-19, not built)**

- [ ] R-37 · `PUT /entities/{id}` only UPDATE: `authz/rego/data/backends/frost_server/data.json`,
  `endpoint_coverage_test.rego`, CREATE-only and UPDATE-only tests. #2545
- [x] R-38 · Dropped 2026-10-19: AC-49 changed to one Data storage for each entity type (as
  built). AC-37 is then "remove the Data storage of one type"; test it again (R-35). #2543, #2548
- [ ] R-39 · API and Pipeline behave the same: align `PutNgsiLdEntity`/`EntityMapper`/`ValueSchemas`
  with `rules.lua` (types, `@context`, sub-attributes R-22); shared test vectors. `EntityMapper`
  drops `dateObserved` as an attribute (AC-47). #2543, #2545
- [ ] R-40 · #2549/AC-48: `NgsiLdSinkStage.bind` sets `Observed At Field`; check its value as
  date-time. #2549 → Designed 2026-10-19 (11.10, D3, D4).
- [ ] R-41 · N1 (AC-50, AC-51): flag "Enable data writes" on the named NGSI-LD API (portal
  model, form, release preview), into the route (config-adapter-apisix), write paths rejected in
  the guard plugin when off. #2545
- [ ] R-42 · D-e: history default on — `application.properties` of config-adapter-ngsild, the
  plugin route value, Helm (civitas-core-deployment#397) and the release notes. #2546
- [x] R-43 · D-g (AC-55, AC-56): flag "Enable subscriptions" on the named NGSI-LD API (portal
  model, form, release preview), into the route; plugin rejects `/subscriptions` when off;
  PAUSE or delete of existing subscriptions when switched off (saga, not only RECONCILE). #2547,
  #2548 — Done 2026-10-20, see section 12, #2547, "R-43".
- [ ] R-44 · Q17 interim: default `reconcileInterval` 1 min (Helm, `application.properties`,
  timer BPMN, `DEPLOYMENT.md`). With 1 min, R-13 gets worse (about 525,000 process instances a
  year): Flowable history cleanup is needed. Events instead of the timer stay a follow-up; until
  then R-6 and R-18 stay relevant. #2548
- [ ] R-45 · N4 (AC-57): wait step in the unrelease saga (request timeout of the route, Pipelines
  stopped) and a test. #2548
- [x] R-46 · Q18 (AC-44): remove the limit of anonymous subscriptions for each Dataset from the
  plugin (`max_anonymous_subscriptions`, count scan, Dataset lock), Helm and the tests. Keep the
  1 h lifetime. This also removes R-19 and the scan part of R-14. #2547 — Done 2026-10-20, see
  section 12, #2547, "R-46".
- [ ] R-47 · Q19 (AC-58): Pipeline sink input form "ready NGSI-LD entity": Dataset into the ID,
  `@context` check, validation against the Data structure version; tests. #2543
- [ ] R-48 · Q16: check that a new Data structure version with other attributes passes the
  release of an NGSI-LD Data storage and that a change of the type name is rejected. #2543, #2548
- [ ] R-49 · AC-49: allowlist of notification targets on the named NGSI-LD API instead of on
  each Data storage (today the union in `NgsiLdSinks.notificationAllowlist`); with R-43. #2547
- [ ] R-50 · AC-3 (Q20): `@context` with the access rules of the Dataset; Permission table
  (section 6), `@context` route, allowed and blocked tests. #2542 → Designed 2026-10-19 (11.10,
  D1, D2, D7); the IRI namespace (D2) also changes.


### Run 3 — after the fixes of 12.11 and 12.12

**Date:** 2026-10-15 · **Commit:** 722c2442 + uncommitted working tree (175 files) of
`feat/ngsi-ld-lean` · **Checked by:** Claude Opus 5.5 (main agent and three new sub-agents) for
linneweber@kernblick.de

**What was run.** This time the running dev environment was used. Its Docker daemon runs in its
own namespace, and only `sudo` reaches its socket.

- **Unit tests, all passed:**
  - Maven: config-adapter 2293, portal-backend 1253, Model Forge 551 (71 skipped),
    nifi-extensions 88, portal-model 62, authz-repository 18.
  - Rego: 425/425. Vitest: 2956 (25 skipped).
- **Plugin tests:** `t/run.lua` passed 103/103 in `apache/apisix:3.17.0-debian`, in 3 of 3 runs.
  In the Python harness one test fails, because the cjson stand-in cannot reproduce an encoder
  error. This is not a finding.
- **Smoke test** `smoke-test.sh` against the running stack: **77/77 passed**. It ran through a
  temporary forwarder to the Scorpio debug port, which the sandbox cannot reach directly. The
  forwarder was removed afterwards.
- **Integration tests:** `DataStructureVersionExactPinIntegrationTest` passed 3/3 with
  Testcontainers. The other `*IT` tests of config-adapter and nifi-extensions failed, because the
  sandbox cannot pull the container images (`ContainerFetchException`). This is the environment,
  not the feature. config-adapter-ngsild has no `*IT` tests.
- **Live attacks** against APISIX, the plugin, OPA and Scorpio, as an anonymous client, a user
  without Permission and a user with all Permissions.
- **Regression:** none. The OPA matrix (5040 decisions) shows no change for STA, OWS or the
  management API.

**Status of the findings of run 2:**
- Fixed: G-1, G-2, G-3, G-6, G-7, G-8, G-9, G-11, G-12 and G-14.
- G-4 is fixed for the case that the spec covers (AC-45).
- G-5 and G-10 are fixed except the known limits that the Decision log records.
- G-13 is fixed except two display points (H-10).

#### Results

| AC | Work item | Result | Evidence |
|---|---|---|---|
| AC-1 | #2543 | passed (unit) | `DataSetServiceTest` (17 NGSI-LD switch tests), `NgsiLdSettingsTest#blankScorpioUrlSwitchesTheAdapterOff` |
| AC-3 | #2542 | passed (unit, smoke) | `NgsiLdContextServiceTest#buildsContext`, smoke "public @context document" |
| AC-4 | #2542 | passed (unit, IT) | `#rejectsOldDraftPinOfAvailableVersion`, `DataStructureVersionExactPinIntegrationTest` 3/3 |
| AC-5 | #2543 | passed (unit, smoke) | `PutNgsiLdEntityTest`, smoke "entity from the SQL pipeline with the Dataset in the ID". See H-3 |
| AC-6 | #2543 | passed (unit) | `PutNgsiLdEntityTest#…ViolatesItsSchema…`, `#withAPatternThatTakesTooLong…` |
| AC-7 to AC-13 | #2544 | passed (unit, Rego, smoke) | Lua tests, OPA matrix; smoke checks for reader, user without Permission, anonymous 401, blocked endpoints, `NGSILD-Tenant` |
| AC-39, AC-40, AC-42 | #2544 | passed (unit, smoke) | Lua tests; smoke "/types of P lists only P", "joinLevel above the maximum rejected" |
| AC-41 | #2544 | **failed** | H-1 (executed live) |
| AC-14 to AC-20, AC-43 | #2545 | passed (unit, Rego, smoke) | Lua tests; smoke checks for create, reader 403, ID without Dataset, batch 207, foreign context, write without context |
| AC-21, AC-22 | #2546 | passed (smoke) | smoke "Temporal API returns both temperature values", "history of W invisible through P" |
| AC-23 | #2546 | code read only | history is on in the dev environment |
| AC-24 to AC-29, AC-31, AC-32, AC-44 | #2547 | passed (unit, Rego, smoke) | Lua tests; smoke checks for subscription ID, AC-25/AC-27 with a reader, allowlist, anonymous, limit. See H-2 |
| AC-30 | #2547 | passed (unit, fake resolver) | shared vectors 130/130 in plugin, backend and frontend; DNS check with a fake resolver (off in the dev environment) |
| AC-33, AC-34 | #2548 | passed (unit, smoke) | smoke "all subscriptions of P inactive", "own subscription active again" |
| AC-35, AC-36 | #2548 | passed (unit) | `$Reconcile#pausesWhenTheOwnerLostTheReadPermission`, `#deletesAnonymousSubscriptionsWhenOpenDataEnds…` |
| AC-37 | #2548 | passed (unit, probe) | `EntityCleanupTest`, `$Prune#…`, `NgsiLdBpmnTest#createProvisionsAndPrunes…`; Java probe of `kept()` with 14 type forms |
| AC-38 | #2548 | passed (unit, smoke) | smoke "entities of P deleted", "entity of W untouched" |
| AC-45 | #2548 | passed (BPMN unit) | `NgsiLdBpmnTest#unreleaseSkipsPauseWithoutNgsildAdapter`, `#deleteSkipsUnprovisionWithoutNgsildAdapter` |

Totals: 42 passed, 1 failed (AC-41), 1 code read only (AC-23).

#### Findings

**H-1 · Critical · `pick` and `omit` bypass the join filter: an anonymous client reads private data of another Dataset (#2544, AC-41)**
- **Steps (executed live):**
  - Someone with write access in open-data Dataset P creates an entity with a Relationship to an
    entity of the private Dataset W.
  - An anonymous client sends
    `GET …/<P>/ngsi-ld/ngsi-ld/v1/entities?type=WeatherObserved&join=inline&joinLevel=1&omit=refDevice{id}`.
- **Expected:** the Relationship keeps only the object ID (AC-41).
- **Actual:** 200, with the embedded entity of W and its private values
  (`"status":"W-PRIVATE-SECRET"`).
- **Cause:**
  - The filter recognizes an embedded entity by its `id` (`rules.lua:1521`, `:1625`, `:1648`).
  - Scorpio 6.0.1 removes `id` and `type` from linked entities when the client asks for it with
    `pick` or `omit`.
  - The plugin allows `pick` and `omit` in the query (`rules.lua:440-480`).
- **Same leak with:** `pick=id,refDevice{status,temperature}`, with `join=flat` (a top-level
  element without `id`), and with `Accept: application/geo+json` (a Feature with `"id":null`).
- **Not affected:** without `pick` or `omit` the filter works. `pick` in the body of
  `POST /entityOperations/query` did not leak.
- **This is a case for the security team** (Secure Development Guide, section 4). The ADR (Q9) is
  also affected: the filter decides the boundary from the form of the response.

**H-2 · Medium · A logged-in user without READ can create subscriptions on an open Dataset, with no lifetime and no count limit (#2547, section 6)**
- **Steps (executed live):** a user without any Permission sends `POST …/<P>/…/subscriptions` to
  open-data P.
- **Expected:** section 6 allows a create only with login and READ, or anonymously with the limits
  of AC-31 and AC-44.
- **Actual:**
  - 201. OPA allows the request as `open_data` (`data.json` `_open_data_methods: ["POST"]`,
    `open_data.rego:47-52`) and does not check that the caller is anonymous.
  - The plugin sees a `sub` and treats the user as an owner, so the 1-hour and 100-subscription
    limits do not apply.
  - The user cannot read the subscription afterwards (403).
  - RECONCILE pauses it within one interval, but it never deletes it.
- **Effect:** notifications go out for up to one interval. Every logged-in user can create paused
  subscriptions in the broker without a limit.

**H-3 · Medium · The Pipeline keeps an ID of its own Dataset with another type part (#2543, G-3)**
- **Steps (probe):** entity type ParkingSpot. Source ID values `urn:ngsi-ld:<P>:Other:1`,
  `urn:ngsi-ld:<P>:`, or `urn:ngsi-ld:<P>:ParkingSpot` (no local part).
- **Expected (12.11):** the type part is always the entity type.
- **Actual:** the value is used unchanged (`NgsiLdIds.java:75-76`, `EntityMapper.java:167-168`).
- **Effect:**
  - The Pipeline writes directly to Scorpio, so the G-3 check of the plugin never runs. The API
    then answers 400 for these entities.
  - With two Data storages A and B in P, sink A with the value `urn:ngsi-ld:<P>:B:1` and sink B
    with local ID `1` upsert into one entity with types [A, B] and mixed attributes.

**H-4 · Low · The `Link rel="next"` header of the broker goes to the client (#2544)**
- It holds the internal path with the `idPattern` of the plugin (`ngsi-ld-guard.lua:365`). It is
  not a usable URL for the client.

**H-5 · Low · Two date forms differ between Pipeline and plugin (#2543, #2545)**
- The Pipeline accepts and the plugin rejects `2024-01-01T10:00:00+01` and `…T10:00:00.Z`.

**H-6 · Low · Attribute checks on PATCH (#2545)**
- `PATCH /entities/{id}/attrs` without a body type checks each attribute against all types of
  the Dataset, not against the type in the ID.
- `validate_attribute_fragment` does not check the ID type when a `Link` or `@context` is
  present.

**H-7 · Low · Proxied writes forward `Authorization`, `Cookie` and `X-Userinfo` to Scorpio (#2544)**
- proxy-rewrite removes only three headers (code read). This is defence in depth only.

**H-8 · Low · The skip of AC-45 cannot tell "NGSI-LD off" from "handler failed to start" (#2548)**
- Delete then skips UNPROVISION with the same WARN, and the data stays without a failure.
- Today only a missing default URL can cause this, so the risk is for later init checks.

**H-9 · Low · ID collisions and odd IDs from the Pipeline (#2543)**
- `42` and `urn:ngsi-ld:ParkingSpot:42` give the same ID. Spaces stay in the ID.
- A Relationship to W becomes an ID in P that points nowhere, so a Pipeline cannot make the
  Relationship of AC-41.

**H-10 · Low · Texts and display (#2543, #2547)**
- /permissions shows the "Dataset Subscription" row also when NGSI-LD is off, only without the
  column (`DataPermissionsTab.tsx:28-47`).
- The backend confirmation text says that entities are deleted also for a change of `element`
  only (`DataSinkService.java:193-196`).
- The frontend dialog says that all data is discarded and recreated by the Pipeline
  (`messages/en.json:1528-1531`). For NGSI-LD this is not true.
- The frontend shows one generic message for an invalid allowlist entry, so the specific G-10
  messages of the backend never appear.

**H-11 · Low · Test gaps**
- No test that the create saga fails at `provision-ngsild` without the handler.
- No unit test of `SagaStepDelegate` for `skipWithoutHandler`.
- No test for a 404 of the temporal query with the history on.
- No test for `DataPermissionsTab` with NGSI-LD off.

**H-12 · High · A Pipeline with a Mapping into an NGSI-LD Data storage fails when the Mapping renames fields (#2543, AC-5, AC-6)**
- **Found:** while the Bruno collection `demo_usecases/bruno/weather-ngsi-ld` was built (code
  read; not run end to end).
- **Steps:** a source Data structure with the field `device_ext_id`, a target Data structure
  with the primary key `id`, and a Mapping `device_ext_id → id`.
- **Expected:** the Data storage uses the target Data structure. The record has the fields of the
  target only.
- **Actual:**
  - The Mapping compiles to `UpdateRecord`, which adds the target fields and keeps the source
    fields (`RecordMappingStage.java`).
  - `PutNgsiLdEntity` rejects every field that is no attribute of the target
    (`EntityMapper.java:94-97`: "the field '…' is not an attribute"). So every record goes to the
    error sink.
  - The same cause makes a primary key that differs from the source field fail.
  - The PostGIS Data storage ignores such fields, so the problem is NGSI-LD only.
- **Workaround:** name the source fields like the target attributes. That defeats the Mapping.
- **Fix direction:** the NGSI-LD Data storage takes only the fields of the target Data structure
  when a Mapping is in front. AC-6 (reject an attribute that the Data structure does not define)
  must still hold for the fields of the target.

**H-13 · Medium · The Data structure editor drops `format: uri` on save (#2542)**
- **Found:** while the Bruno collection was built (code read).
- **Effect:** a field that the attribute typing rule makes a Relationship (`ref…` with
  `format: uri`) becomes a plain Property after one save in the editor. There is no way to model
  a Relationship in the editor.
- **For now:** `refDevice` in the demo is a plain string (Property). Whether the editor gets
  Relationship support was a Product Owner point: decided 2026-10-19 (F11), the format `uri` on
  String attributes stays (H-13), no own field type.

#### Security check

| Check | Result |
|---|---|
| Permissions (section 6) | OPA matrix of 5040 decisions without deviation from the mapping. A gap in the combination of OPA and plugin: H-2 |
| Dataset boundary | Path, IDs, `idPattern`, keys, `@context`, batch, GeoJSON, temporal, subscriptions: held live and in unit tests. **Broken by `pick`/`omit` with `join`: H-1** |
| Anonymous | Write 401, limit and lock (live: 8 parallel creates gave 3×201 and 5×403): passed |
| Input validation | Shared target vectors 130/130 in three layers; ID type rule in the plugin (G-3) passed; Pipeline gap: H-3 |
| SSRF | DNS check fail closed, IPv4-mapped forms blocked: passed (fake resolver). DNS rebinding needs the egress NetworkPolicy of civitas-core-deployment#397 |
| Errors and logs | Broker headers limited; error bodies echo only client input; internal `Link`: H-4 |
| Defaults | passed |
| Secrets and URLs | passed. Credential headers to the broker: H-7 |
| TR-03187 | W-1 and W-3: not met while H-1 is open. W-12, W-13, W-15, W-16, AR-14, L-2: met. AR-16, CT-1 to CT-5: not checkable before civitas-core-deployment#397 |

#### Recommendation

Ready for review: **no**.
- H-1 is Critical: an anonymous client reads private data of another Dataset. This is a case for
  the security team.
- H-12 is High: a Pipeline with a Mapping that renames fields cannot write into an NGSI-LD Data
  storage (added after run 3).
- The ADR (Q9) is still open.

The phases stay `implemented`.

**Test data left in the dev environment:**
- In the old smoke-test Datasets P `0e7a4ddf…` (open data) and W `7e93277c…` (private, both
  AVAILABLE): the entities `…:WeatherObserved:qa3secret` (in W), `qa3atk` and `qa3atk2` (in P), 3
  anonymous subscriptions, and one subscription of the user without Permission (in P).
- The users `smoke-none-*` and `smoke-reader-*` from the smoke-test runs.

They are kept so that H-1 and H-2 can be reproduced.

### Run 2 — after the fixes of 12.10

**Date:** 2026-10-15 · **Commit:** 722c2442 + uncommitted working tree (168 files) of
`feat/ngsi-ld-lean` · **Checked by:** Claude Opus 5.5 (main agent and three new sub-agents) for
linneweber@kernblick.de

**What was run and what not.**

- **Run, all passed:**
  - Maven: config-adapter 2279 (`-DskipITs`), portal-backend 1103, Model Forge 551 (71 skipped),
    nifi-extensions 82, portal-model 62, authz-repository 18. PMD and SpotBugs found 0 problems.
  - Rego: 425/425.
  - Frontend: vitest 2822 (25 skipped); eslint on the changed files: 0 errors.
  - Plugin `t/run.lua`: 90/90 in the LuaJIT harness. One test is flaky (G-12).
- **Not run:**
  - Docker is still not available. So the `*IT` tests, the smoke test and all E2E checks did not
    run. The 74/74 result in 12.10 is the developer's result.
  - The real `resty.dns.resolver` did not run. The DNS check ran with a fake resolver.
- **Regression:** none. No test that passed before fails now, and the behaviour for STA, OWS and
  PostGIS did not change.

**Status of the findings of run 1:**
- F-1 to F-14 are fixed.
- F-15 is fixed except one point: the /permissions overview still shows the Manage column (G-13).
- F-1 is fixed in the plugin by the DNS check (E2). DNS rebinding stays possible, because Scorpio
  resolves the name again at delivery. Only the egress NetworkPolicy of civitas-core-deployment#397 closes that.

#### Results

| AC | Work item | Result | Evidence |
|---|---|---|---|
| AC-1 | #2543 | passed (portal; Helm part not checked) | `DataSetServiceTest#rejectsStageWithNgsiLdApiWhenDisabled`, `#rejectsReleaseWithNgsiLdSinkWhenDisabled`, `DataSinkServiceTest#shouldRejectNgsiLdSinkWhenDisabled`, `NgsiLdReconcileBpmnTest#skipsTheStepWithoutNgsildAdapter`. See G-4 |
| AC-3 | #2542 | passed (unit) | `NgsiLdContextServiceTest#buildsContext`, `NgsiLdContextControllerTest#servesCacheableJsonLd` |
| AC-4 | #2542 | passed (unit) | `#rejectsDraftVersion`, `#rejectsOldDraftPinOfAvailableVersion` (stub only, G-14), `NgsiLdContextControllerTest#answersNotFound` |
| AC-5 | #2543 | passed (unit) | `PutNgsiLdEntityTest#onTrigger_withAPlainKey_buildsAnNgsiLdUrnInTheDataset` |
| AC-6 | #2543 | passed (unit) | `PutNgsiLdEntityTest#onTrigger_withAValueThatViolatesItsSchema_routesOnlyThatRecordToFailure`, `#…WithoutARequiredAttribute…`. See G-5, G-6 |
| AC-7, AC-10, AC-11, AC-13, AC-39 to AC-42 | #2544 | passed (unit) | Lua `t/test_path_query.lua`, `t/test_responses.lua`; `ApisixSagaHandlerTest$NgsiLdNamedApi` |
| AC-8, AC-9, AC-12 | #2544 | passed (Rego) | `test_ngsi_ld_denied_for_other_dataset`, `open_data_test`, `test_anonymous_blocked_ngsi_ld_endpoints_401` |
| AC-14 | #2545 | code read only | developer smoke test (12.10), not repeated |
| AC-15, AC-16 | #2545 | passed (Rego) | `test_ngsi_ld_reader_cannot_write_or_manage`, `test_anonymous_open_ngsi_ld_writes_denied`; probes CREATE-only and UPDATE-only |
| AC-17 to AC-20 | #2545 | passed (unit) | Lua `t/test_entities.lua`, `t/test_context_keys.lua` |
| AC-43 | #2545 | passed (unit, executed) | Lua tests (AC-43); harness probes with body type, ID type, batch. See G-3 |
| AC-21, AC-23 | #2546 | code read only | no history in the harness; developer smoke test for AC-21 |
| AC-22 | #2546 | passed (unit) | Lua prefix rules for `/temporal` |
| AC-24 to AC-29, AC-31 | #2547 | passed (unit) | Lua `t/test_subscriptions.lua`, `t/test_targets.lua` |
| AC-30 | #2547 | passed (unit, executed with a fake resolver) | `NotificationAllowlistPatternTest#rejectsInternalHost`, `ngsiLdService.test.ts`; plugin DNS probes: `kubernetes.default`, `*.nip.io`, NXDOMAIN, timeout → 403 |
| AC-32 | #2547 | passed (Rego) | `test_anonymous_not_open_ngsi_ld_subscription_denied` |
| AC-44 | #2547 | passed (unit) | Lua `anonymous limit: count of live anonymous subscriptions` |
| AC-33 to AC-36 | #2548 | passed (unit) | `NgsiLdSagaHandlerTest$Pause`, `$Reconcile#…`, `#neverResumesAnExpiredSubscription` |
| AC-37 | #2548 | **failed** | G-1 |
| AC-38 | #2548 | passed (unit, fake broker) | `$Unprovision#deletesSubscriptionsEntitiesAndHistoryOfTheDatasetOnly`, `#isIdempotent`. See G-7 |

Totals: 39 passed (by unit or Rego tests, none end to end in this run), 1 failed, 3 code read only.

#### Findings

**G-1 · Critical · PRUNE deletes entities with more than one type, without a confirmation (#2548, AC-37)**
- **Steps:** Dataset P has two NGSI-LD Data storages, types A and B. A client with CREATE posts
  an entity with `"type": ["A", "B"]`; the plugin accepts it (`rules.lua`, `entity_types_of`).
  Then unrelease P, and release P again without any change.
- **Expected:** the entity stays.
- **Actual:** `EntityCleanup.kept()` returns false for every type that is not a string
  (`EntityCleanup.java:95-97`). So PRUNE deletes the entity and its history. This was executed
  against `kept()` with a Java probe (`/tmp/verify-lean/ca2/Probe.java`).
- **Probable second way in (not run against Scorpio):** after a confirmed change of the Data
  structure version, the old entities stay. The Pipeline writes with `upsert?options=update`,
  which probably merges the old and the new type IRI into a type array. The next release, without
  a change and without a confirmation, then deletes these entities.

**G-2 · Medium · The response filter fails open (#2544)**
- **Cause:** when `cjson.decode` or `cjson.encode` fails, or the Content-Type does not contain
  "json", the plugin sends the body of the broker unfiltered (`ngsi-ld-guard.lua:1007-1038`).
- **Possible attack (not proven end to end):** a client with write access stores a value that is
  nested about 1000 levels deep. With `join`, the response is deeper than the cjson decode limit.
  Linked entities of other Datasets then go out unfiltered.
- **Expected:** fail closed for a boundary control. This is a question for the security architect
  together with Q9.

**G-3 · Medium · The type part of the entity ID is not checked against `type` (#2545)**
- **Steps (executed):** create `{"id":"urn:ngsi-ld:P:ParkingSpot:1","type":"ParkingSite"}`. It is
  accepted.
- **Effect:** a later `PATCH /entities/{id}/attrs` without a `Link` header gets the ParkingSpot
  context (AC-43), so the attribute is stored under the IRI of the wrong type. An ID such as
  `urn:ngsi-ld:P:Evil:1` with type ParkingSpot is accepted, and every later PATCH without `Link`
  then gives 400.

**G-4 · Medium · With NGSI-LD off, an NGSI-LD Dataset cannot be unreleased or deleted (#2543, #2548, E3)** — refined 2026-10-15: AC-45, Decision log; to be implemented in #2548
- **Steps:** a released Dataset with an NGSI-LD API. The Operator switches NGSI-LD off. The Data
  Owner unreleases the Dataset, then deletes it.
- **Expected:** the Data Owner can clean up the Dataset.
- **Actual (code read):**
  - The NGSI-LD API sets `hasNgsiLdSink` (`FlowableTriggerConsumer.java:232-235`).
  - `pause-ngsild` fails, because the handler is not registered. By then the saga has already
    deleted the route and the Pipelines.
  - The portal sets the Dataset back to AVAILABLE (`DataSetService.java:835-840`). It shows as
    AVAILABLE, but nobody can reach it.
  - Delete needs a status other than AVAILABLE, and the delete saga would also fail at
    `unprovision-ngsild`.
- **Workaround:** switch NGSI-LD on again.
- A missed edge case of E3 and a candidate for `/refine-spec`. No test covers it.

**G-5 · Medium · The Pipeline and the plugin validate some values differently (#2543, E6)**
- `format` (date-time, date, time) is checked only in NiFi; api7/jsonschema 0.9.8 has no format
  check.
- Empty `[]` and `{}`: api7 treats them as both object and array; NiFi does not.
- Regex dialect: PCRE and `java.util.regex` differ, for example `[[:digit:]]`.
- The GeoJSON `type` value is checked only in the plugin.

**G-6 · Medium · ReDoS in the Pipeline (#2543)**
- `ValueSchemas.java:235` runs `Pattern.find` with no time limit.
- The Data structure author writes the pattern, but the external data source writes the input.
  So bad source data can block a NiFi thread that all Pipelines share.
- 12.10 lists this as a known limit. The plugin side has the PCRE match limit.

**G-7 · Low · The removal of the history is not proven against Scorpio (#2548)**
- A 400 to the temporal query counts as "history off" (`ScorpioClient.java:137`). If Scorpio
  rejects this form of query, the history stays, and nothing reports it.
- A batch delete with 207 counts as success (`ScorpioClient.java:182`).

**G-8 · Low · Load from unauthenticated requests (#2547)**
- Each subscription create or PATCH makes up to about 8 DNS queries (2 s timeout, 2 tries).
- Each anonymous create also reads all subscriptions of the broker, also when the limit is reached.
- The count for AC-44 is not serialized, so parallel creates can pass the limit.
- The plugin has no rate limit.

**G-9 · Low · Small gaps in the address check (#2547)**
- `::ffff:0:a.b.c.d` (SIIT) is not blocked.
- The plugin resolves with the search domains and resolver of the APISIX pod, not those of the
  Scorpio pod.
- The "known limits" in 12.10 do not repeat DNS rebinding (only 12.9 does).

**G-10 · Low · Allowlist details (#2547)**
- `https://*.co.uk/` is accepted (public suffix with two labels). The DNS check still blocks
  internal addresses.
- NBSP in the path: the backend accepts, the frontend rejects.
- `http://localhost:8080/` is rejected with a message about `*`, which does not match.

**G-11 · Low · Defence in depth (#2544)**
- OPA allows some requests that only the plugin stops (404 or 405): anonymous
  `POST subscriptions/{id}`, `GET temporal/<anything>`, `POST entities/{id}`, `POST types`,
  `PUT entities/{id}/attrs`.
- The plugin schema has no `minItems` for `entity_types`.

**G-12 · Low · Flaky unit test.** `geo+json: inline filter in feature properties`
(`t/test_responses.lua:87`) compares JSON text, and the key order changes between runs. It
failed 1 time in 6 runs.

**G-13 · Low · Texts and display**
- The /permissions overview shows the Manage column also when NGSI-LD is off
  (`PermissionsTable.tsx:82-85`).
- An update of the metadata of a released NGSI-LD Dataset still starts a saga when NGSI-LD is off
  (`DataSetService.java:429-439`).
- The confirmation for an `element` change of an NGSI-LD Data storage says "rebuilds the sink's
  table" (`DataSinkService.java:197`). For NGSI-LD this is not true.
- `DEPLOYMENT.md:269` says that the timer is not deployed with NGSI-LD off. A timer from an
  earlier deployment stays; it skips without an error.

**G-14 · Low · Test gaps**
- `#rejectsOldDraftPinOfAvailableVersion` only stubs the repository. No test covers the
  repository query.
- No Rego test for `PATCH entities/{id}/attrs/{attr}` or `entityOperations/update`.
- Backend and frontend use separate case lists for the allowlist, so the two can drift apart.
- No test for unrelease or delete without the `ngsild` adapter (G-4).
- AC-1: the switch to INFO for a disabled adapter has no test.

#### Security check

| Check | Result |
|---|---|
| Permissions (section 6) | Allowed and blocked Rego tests for every row; no request found that OPA and the plugin both allow against the spec. Defence in depth: G-11 |
| Dataset boundary | Path, IDs, `idPattern`, keys, `@context`, batch, `join`, GeoJSON, `/types`, POST temporal query, subscriptions: unit tests pass, and no bypass was found. Fail open: G-2 |
| Anonymous | Read, subscription create and the limit (AC-44) on open data only. Load: G-8 |
| Input validation | Same rules for targets in portal and plugin (54 of 55 cases). Value validation differs between Pipeline and plugin: G-5. ReDoS: G-6 |
| SSRF | DNS check, fail closed: passed. DNS rebinding needs the egress NetworkPolicy (civitas-core-deployment#397). G-9 |
| Errors and logs | Owner masked, no broker body in errors: passed (F-12) |
| Defaults | NGSI-LD off, history off, `resolve_targets` true, 1 h, joinLevel 1, 100 anonymous subscriptions: passed |
| Secrets and URLs | No secret in the code; `.env.local` removed: passed |
| TR-03187 | W-1, W-3, W-12, W-13, W-15, W-16, AR-14, L-2: met in the code. AR-16 and CT-1 to CT-5: not checkable before civitas-core-deployment#397 |

#### Recommendation

Ready for review: **no**.
- G-1 is Critical (data loss without a confirmation).
- The integration and E2E checks did not run in this check.
- The ADR (Q9) is still open.

The phases stay `implemented`. G-2 goes to the security architect together with Q9. G-4 is a
candidate for `/refine-spec`.

### Run 1 — before the fixes (outdated)

> **Refinement 2026-10-15:** the findings below were worked through with `/refine-spec` (Decision
> log E1–E9). AC-1, AC-6, AC-12, AC-30, AC-37 changed, AC-43 and AC-44 are new. The results
> below are therefore outdated for these criteria; run `/verify` again after the fixes.

**Date:** 2026-10-15 · **Commit:** 722c2442 + uncommitted working tree (165 files) of
`feat/ngsi-ld-lean` · **Checked by:** Claude Opus 5.5 (main agent and three sub-agents) for
linneweber@kernblick.de

**What was run and what not.**

- **Run, all passed:**
  - Maven unit tests: config-adapter 2263, portal-backend 1059, Model Forge 551 (71 skipped),
    nifi-extensions 74, portal-model 62 and authz-repository 18. They ran in a separate local
    Maven repository, so `~/.m2` did not change. PMD and SpotBugs found 0 problems.
  - Rego: 422/422 tests (`opa test policy lib providers test data`).
  - Frontend: vitest 2814 tests (25 skipped), and eslint on the changed files.
  - Plugin unit tests `t/run.lua`: 75/75. They ran under a substitute harness (LuaJIT through
    lupa, real api7/jsonschema, a cjson stand-in in Python), not in the APISIX image.
- **Not run:**
  - Docker is not available in the sandbox. So the `*IT` tests, the smoke test `smoke-test.sh`
    and all E2E checks did not run. The 61/61 result in 12.8 is the developer's result. It was
    not repeated.
  - `ngsi-ld-guard.lua` (the nginx phases) was checked by reading the code only.
  - `tsc` reports 40 errors, all in test files that this change does not touch (12.9).
- **Regression:** no test that passed before fails now.

civitas-core-deployment#397 is `planned` and was not checked (AC-2 not checked; AC-1 only for the portal switch). Many
attacks on the plugin were checked by reading the code only. The evidence column says this where
it applies.

### Findings (all work items)

**F-1 · Critical · Cluster-internal notification targets pass both allowlist checks (AC-30, section 7)**
- **Steps:** a jshell run against `NotificationAllowlistPattern` (`target/classes`), and reading
  `rules.lua:1662-1760`. Allowlist entries and targets: `https://kubernetes.default/`,
  `https://portal-backend.civitas/`, `https://*.nip.io/`, `https://10.0.0.5.nip.io/`.
- **Expected:** rejected. Section 7 says that private and cluster-internal targets are always
  blocked.
- **Actual:** the portal and the plugin accept all four entries. Names of the form
  service.namespace resolve through the Kubernetes DNS search path. Wildcard DNS can point to
  private addresses. The only planned control is the egress NetworkPolicy, and it does not exist
  yet (civitas-core-deployment#397). This is a case for the security team (SSRF).

**F-2 · High · AC-37 cannot be reached, and data stays after a confirmed data-loss change (#2548)**
- **Steps:** release P with an NGSI-LD Data storage, unrelease P, then delete the Data storage, or
  change its `entityType` with `confirmDataLoss=true`, then release P again.
- **Expected:** the entities, the history and the subscriptions of the removed type are deleted.
- **Actual:**
  - Deleting the Data storage returns 409, because a provisioned Data storage can be deleted only
    together with the Dataset (`DataSinkService.java:433-438`).
  - Release always starts the create saga, and `dataset-create.bpmn` has no PRUNE step.
  - PRUNE runs only in the update saga, and that saga cannot change Data storages.
  - So after an `entityType` change, the old entities stay in Scorpio, and the API of P still
    serves them. The `$Prune` unit tests pass, but no product path reaches PRUNE.
- Candidate for `/refine-spec`: AC-37 conflicts with the existing rule for provisioned storage.

**F-3 · Medium · PRUNE makes updates of all Datasets depend on Scorpio (`dataset-update.bpmn`)**
- **Steps:** NGSI-LD on, Scorpio down. Change the metadata of a released Dataset that has only
  FROST or PostGIS.
- **Expected:** the update succeeds.
- **Actual:** PRUNE runs for every Dataset when the handler is registered, and it calls
  `checkReachable()` first. So the step fails, and RESTORE_ROUTE runs. Proven by
  `NgsiLdBpmnTest#updatePrunesAlsoWithoutNgsiLdSink` and `#updateFailedPruneRestoresRoute`. The
  flowable README says that a failing prune is absorbed, but it is not.
- **Workaround:** start Scorpio, then retry.

**F-2 and F-3 have one cause: PRUNE is in the wrong saga.**
- **Why the gate is so wide:** the portal does not send the removed Data storages. When the last
  NGSI-LD Data storage is gone, `hasNgsiLdSink` is false, but PRUNE must still delete the data
  that is left. So the gate can only ask "is the adapter registered?"
  (`dataset-update.bpmn:257-258`).
- **Why PRUNE in the update saga does nothing useful:** the update saga runs only for metadata
  changes of released Datasets. There the Data storages cannot change, so PRUNE never finds data
  to delete. It only makes every update depend on Scorpio (F-3).
- **Where PRUNE is needed:** a Data storage changes only with unrelease, change and release. The
  release runs the create saga, and the create saga has no PRUNE step (F-2).
- **Proposal:** move PRUNE into the create saga and remove the NGSI-LD step from the update saga.
  The GeoServer storage does the same with `PRUNE_FEATURE_TYPES`. This probably fixes F-2 and F-3
  together.
- **Open question for `/refine-spec`, together with AC-37:** must a release fail when Scorpio is
  not reachable and the Dataset had NGSI-LD data before?

**F-4 · Medium · The plugin does not see the pause marker when `receiverInfo` is a single object**
- **Steps:** with the harness, `rules.prepare_subscription` in PATCH mode, body
  `{"notification":{"endpoint":{"uri":"https://hook.example.com/n","receiverInfo":{"key":"X-Civitas-Paused-By-Platform","value":"true"}}}}`.
- **Expected:** 400, as for the array form.
- **Actual:** ACCEPTED (executed). `has_pause_entry` and `strip_marker` handle only arrays
  (`rules.lua:2010-2018`). The config adapter states that Scorpio returns a single entry as an
  object (`Subscriptions.java:123-130`). So the marker is probably also not hidden in responses.
  The impact is low, because RECONCILE still checks the Dataset status and the read Permission.

**F-5 · Medium · The feature switch is not checked on stage and release (AC-1)**
- **Steps:** an existing Dataset with an NGSI-LD Data storage and an NGSI-LD API. Set
  `civitas.ngsild.enabled=false`, then stage and release the Dataset.
- **Expected:** blocked.
- **Actual:** stage succeeds (`DataSetService.java:454-470`). Release publishes a create saga for
  a broker that does not exist (`:550-577`).

**F-6 · Medium · A `@context` URL of an old draft pin returns 200 (AC-3, AC-4)**
- **Cause:** `NgsiLdContextService.java:189-196` uses `GoverningVersionLookup.governing()`, which
  matches by structure and major version, not by the exact pin.
- **Effect:** an old draft pin of a record that is now AVAILABLE gets a context built from the
  draft model. Draft attribute names become public, and one version has more than one context.
- Also: the term IRIs depend on `civitas.api.base-url`. The plugin has its own context base
  setting, and nothing checks that the two values are equal. This is missing in section 8.

**F-7 · Medium · A write without `@context` passes the plugin (AC-20)**
- **Cause:** the context is checked only when the client sends one (`rules.lua:945`,
  `ngsi-ld-guard.lua:733-741`). Read from the code only.
- **Effect:** Scorpio expands the terms with the default vocabulary. Queries with the Dataset
  context and the `/types` counts then do not find the entities. This does not break the Dataset
  boundary.

**F-8 · Medium · The portal and the plugin check allowlist entries with different rules**
- **Actual:**
  - The portal accepts `*.local`, `*.internal`, `*.home.arpa`, `192.0.2.x`, `198.18.x`, the ports
    `0` and `99999`, and `..` and `%2e%2e` in the path. The plugin blocks these entries at
    runtime.
  - In the plugin, `*` matches parts of a label: `https://*allowed.example.com` matches
    `evilallowed.example.com`.
  - The frontend has no length limit and no count limit; the backend has both.

**F-9 · Medium · The Pipeline does not validate values (AC-6, Decision log "same data quality")**
- **Actual:** `EntityMapper` checks attribute names and the forms of Relationship and GeoJSON only.
  It does not check value types, enums or required attributes, as the plugin does for API writes.
- **Effect:** a Pipeline can store values that the API rejects.

**F-10 · Medium · UNPROVISION can leave history behind (AC-38)**
- **Actual:** the history is deleted only for IDs that are still current
  (`EntityCleanup.java:286-288`), in one pass. History of entities that were deleted earlier
  stays. Read from the code only; the behaviour of Scorpio was not checked.

**F-11 · Medium · `EntityCleanup.deleteExcept` does not check the prefix before it deletes**
- **Actual:** it deletes every ID that the broker returns (`EntityCleanup.java:277-291`). The query
  itself is safe: the UUID is checked, and the type goes in as a value.
- **Effect:** if a broker version ignores `idPattern`, the entities of all Datasets are deleted.
  Defence in depth is missing.

**F-12 · Medium · Personal data in logs (SDG section 3, error handling and logging)**
- **Actual:**
  - Subscription IDs contain the `sub` of the owner. They are logged unmasked at INFO and WARN
    (`SubscriptionReconciler.java:167-170, 193`). `PiiMaskingUtil` exists and is not used.
  - `ScorpioClient.java:218` puts the response body of the broker into the exception message,
    which goes into the logs and into `sagaError`.

**F-13 · Medium · Blocked paths for logged-in users without a Permission are not tested end to end (section 6)**
- **Actual:**
  - The smoke test uses one user with all rights. So AC-8, AC-15, AC-25 and AC-27 have no
    integration test with a logged-in user who is blocked. 12.8 claims AC-25 and AC-27 as covered.
  - Rego has no blocked test for clients with only CREATE or only UPDATE on upsert and PUT.
  - AC-32 has no test.
  - The `/entityMap` and `/csourceSubscriptions` endpoints, and anonymous calls to the blocked
    endpoints, have no tests.

**F-14 · Medium · Untracked `dev-environment/.env.local` holds a `CIVITAS_MASTER_KEY`**
- **Actual:** the file is not in `.gitignore`, and no script uses it. A `git add -A` would commit
  the key.

**F-15 · Low · Smaller points**
- RECONCILE resumes subscriptions that have an owner without an expiry check
  (`SubscriptionReconciler.java:100-105`; AC-34).
- With NGSI-LD off, the reconcile timer still runs every 5 minutes, and each start logs an ERROR
  with a stack trace (`SagaComponentFactory.java:90`).
- NiFi retries without end when the broker is down. The edge case in section 5 says "then shows
  the error".
- The plugin trusts `X-Userinfo`. This is safe only when the global rule removes the header before
  openid-connect runs. The dev environment has this rule; production cannot be checked before
  civitas-core-deployment#397.
- There is no limit on the number of anonymous subscriptions. There is no minimum for
  `throttling` or `timeInterval`.
- The subscription list reads up to 100 × 1000 entries for each call. Response bodies are buffered
  without a limit (12.9).
- With `join=flat` and `Accept: application/geo+json`, entities in `features[]` are not filtered
  (code read only; depends on Scorpio).
- AC-12: an anonymous client probably gets 401 from OPA, not 403.
- `PUT …/attrs/{attr}` needs only UPDATE. The row "upsert, replace (PUT)" in section 6 needs a
  decision. → Decided 2026-10-19: `PUT /entities/{id}` needs only UPDATE (Decision log).
- `POST /temporal/entityOperations/query` is denied.
- The Permission grid shows MANAGE also when NGSI-LD is off.
- Text in 12 (#2547, #2548): the marker is `X-Civitas-Paused-By-Platform` in `receiverInfo`, not
  `civitasPausedByPlatform`. Resume removes the marker; it does not set it to `false`.

### Security check (all work items)

| Check | Result |
|---|---|
| Permissions (section 6) | OPA mapping complete; no path found that OPA allows and the spec blocks (code read). Missing blocked tests: F-13 |
| Dataset boundary in the plugin | Path, ID prefix, `idPattern`, `id` lists, keys, `@context`, batch, `join`, `/types`, subscription IDs: unit tests pass and the code reading found no bypass. Not run against APISIX and Scorpio here. Gaps: F-4, F-7 |
| Anonymous | Only read and subscription create on open data, 1 h maximum (code and unit tests). AC-32 untested (F-13) |
| Input validation | At the first entry point (plugin, portal). Different rules in portal and plugin: F-8 |
| SSRF | Finding F-1 |
| Errors and logs | Denials logged without payload. Personal data in adapter logs: F-12 |
| Defaults | NGSI-LD off, history off, 1 h, joinLevel 1, allowlist empty: passed. Feature switch gap: F-5 |
| Secrets and URLs | No secret in tracked code. Untracked key file: F-14. No sensitive data in URLs, except the owner `sub` in the subscription ID (by design, section 7) |
| TR-03187 | W-1, W-3, W-12, W-13, W-15: met in the code. W-16 and AR-14: not met (F-1). L-2: partly (F-12). AR-16, CT-1 to CT-5: not checkable before civitas-core-deployment#397 |

### civitas-core-deployment#397

#### Run 4 — 2026-10-21 (after the fixes of Z-1 to Z-3)

**Date:** 2026-10-21 · **Commit:** not committed; civitas-core-deployment `28f4521a` + working
tree of `feat/397-scorpio-ngsild`, civitas-core-platform `d11e75ae` + working tree of
`feat/ngsild-release-images` (not changed since Run 2) · **Checked by:** Claude (verify
sub-agent, fourth run) for linneweber@kernblick.de

| Check | Result | Evidence |
|---|---|---|
| AC-1 | passed (deployment part) | `test_ngsild_is_off_by_default` |
| AC-2 | passed (configuration) | `test_ngsild_on_with_the_platform_database`, `test_ngsild_with_external_database_and_history_off` |
| AC-2 | code read only (runtime) | No cluster |
| Z-1 fix: README "Switch NGSI-LD off" | code read only | The text now agrees with the Job `apisix-static-configuration` (only `PUT`). The commands fit the chart: service `apisix-admin`, port 9180 (configuration values), Secret `apisix-admin-credentials`, key `admin`. The order routes, services, plugin configs is necessary: the route refers to the service (`service_id`) and to the plugin config (`plugin_config_id`) with the same ID, and APISIX does not delete an object that a route still uses. Admin API not run |
| Z-2 fix: location with `normalize_uri_like_servlet` | passed (harness) | Own LuaJIT harness (`lupa`) with the APISIX 3.18.0 function `normalize_uri_like_servlet` (`init.lua:454-489`): 20 000 random raw URIs with `;` parameters on each segment and extra segments. 16 647 are routed and rewritten to `/ngsi-ld/` (`PathRewrite` pattern, case-sensitive); the new location pattern matches the raw `$uri` of all of them (0 misses). The pattern of Run 3 misses 10 660 of them, so the harness finds the gap. An empty segment with parameters (`/;x/v1/...`) gets 400 from APISIX. nginx not run |
| Z-2 fix: global rule | passed (harness) | Rendered function (`serverless-post-function`) run in LuaJIT with stubs, PCRE replaced by Python `re`: 503 without the plugin for 8 NGSI-LD paths (upper case, `;` on all five segments, `;` without value, trailing newline); no effect on STA slug `ngsi-ld`, `ngsi-ldx`, other sub-paths, and with the plugin loaded |
| Z-2 fix: README and test | passed | README warns about an own `httpSrv` snippet and keeps the warning about `serverless-post-function`. Own mutation: the location without `(;[^/]*)?` on `/v1` and `/datasets` makes `test_ngsild_is_off_by_default` fail |
| Z-3 fix: test | passed | `test_network_policies_stay_when_some_parts_of_a_component_are_off`. Own mutation of Run 3 (`(lt $enabledParts $switchedParts)`): the test fails |
| New attempts past the two lines | passed (code read, harness) | `match_uri_encoded_slash`: the router value differs from `$uri` only by `%2F` and is used only when the full decode is equal to `$uri`; the route prefix `/v1/datasets/<uuid>/<slug>/ngsi-ld/` therefore is also in `$uri`. Trusted `X-Forwarded-*` headers do not change the URI (`init.lua:718`). Only one `server` block runs `http_access_phase` (`ngx_tpl.lua:745`), and it has the snippet; no `error_page` sends the 503 back into APISIX. A trailing newline (`%0A`) is matched by both patterns. Addresses of the route outside `/ngsi-ld/` go to `/not-found` |
| Regression | passed | 15 of 15 tests pass; `SKIP=prettier pre-commit run --files` on the 32 changed and untracked files: all hooks pass. Hash of `git diff 28f4521` plus untracked files the same before and after the mutations |
| nginx accepts the location | code read only | No nginx on the machine; the form is the same as in Run 3 (quoted regex) |
| Q22 images and CI jobs | code read only | No Docker; not changed since Run 2 |
| Linkerd variant | code read only | No cluster |

Counts: 8 passed, 0 failed, 5 code read only. Kyverno was not run again: since Run 3 only the
pattern text in the APISIX ConfigMap and in the Job script changed, no resource.

Status of the findings of Run 3:

| Finding | Status |
|---|---|
| Z-1 · Low | Closed (README text; the delete commands not run) |
| Z-2 · Low | Closed. (b) is now blocked by both lines; (a) and (c) have a README warning. Rest as accepted in Run 3: with NGSI-LD on and a plugin that did not load, the rule is the only line |
| Z-3 · Low | Closed |
| Y-2 · Low | Accepted by the developer (release creates the image versions) |
| Y-4, Y-5 · Low | Deferred (see Run 3) |

##### Findings

None.

##### Missed edge cases (candidates for `/refine-spec`)

- With NGSI-LD on and the plugin loaded, the rule does not check that the matched route has the
  `ngsi-ld-guard` plugin. A route to Scorpio without the plugin (for example from an error in the
  config adapter, #2544) reaches the broker without the rules of the Dataset. The README sentence
  "So no route reaches the broker without the rules of its Dataset" is true only for the case
  "plugin not loaded". Proposal (defence in depth, not required for #397): the rule also returns
  503 when the NGSI-LD path matches and the route has no `ngsi-ld-guard` in its plugins.

##### Security check

- Permissions: section 6 rules are in the plugin and OPA (other work items). Direct path with
  NGSI-LD off: passed (harness, code read of APISIX 3.18.0), two lines, also with
  `normalize_uri_like_servlet`. Not checked on a running nginx.
- Input: `;`, `%2F`, case, trailing newline, empty segments tried: passed (harness, code read).
- Errors and logs: no change since Run 3: passed.
- Defaults: no change since Run 3: passed.
- Secrets and URLs: the README command reads the admin key from the Secret and sends it in a
  header, not in the URL: passed. Y-5 deferred.
- TR-03187: as Run 3 (AR-16 in the templates, W-16 second line, CT-1 to CT-5 and CT-8 code read).
  ADR 043 not met: deviation 3, Q10 open.

##### Recommendation

Ready for review: yes. No finding is open from Run 3; no new finding. Tell the security team
about the two lines and the missed edge case above in the MR (Secure Development Guide, section
4). Merge note as in Run 3: merge the platform branch first. Next step: `/deliver 397`.

Tests run: `pytest -q tests/test_environments_config.py` 15 passed; mutations M-Z2 (location
without the `;` groups) and M-Z3 (networkpolicies): the named test fails; files restored;
pre-commit (prettier skipped, no Node.js); own LuaJIT harnesses in `/tmp` (rule, normalize fuzz).
No environment file changed.

#### Run 3 — 2026-10-20 (after the fixes of Y-1, Y-3, Y-6, Y-7)

**Date:** 2026-10-20 · **Commit:** not committed; civitas-core-deployment `28f4521a` + working
tree of `feat/397-scorpio-ngsild`, civitas-core-platform `d11e75ae` + working tree of
`feat/ngsild-release-images` (not changed since Run 2) · **Checked by:** Claude (verify
sub-agent, third run) for linneweber@kernblick.de

| Check | Result | Evidence |
|---|---|---|
| AC-1 | passed (deployment part) | `test_ngsild_is_off_by_default`; own default render: NetworkPolicies the same as `28f4521` |
| AC-2 | passed (configuration) | `test_ngsild_on_with_the_platform_database`, `test_ngsild_with_external_database_and_history_off` |
| AC-2 | code read only (runtime) | No cluster |
| Y-1 fix: nginx location wins over the APISIX locations | code read only | APISIX 3.18.0 `cli/ngx_tpl.lua:745-1130`: one `server` (`default_server`, `server_name _`) for all hosts; the snippet is in that server; the other locations are `location /` (plain prefix, no `^~`), `= /apisix/nginx_status`, `= /proxy_mirror*` and named locations. nginx selects a matching regex location before a plain prefix location, so the location answers before `access_by_lua` of APISIX. Rendered ConfigMap: `nginx_config.http_server_configuration_snippet` with NGSI-LD off, not with NGSI-LD on. nginx not run |
| Y-1 fix: same URI in nginx and APISIX | passed (code read, own harness) | Without `normalize_uri_like_servlet`, the router, `proxy-rewrite` (`regex_uri` on `ctx.var.uri`, `proxy-rewrite.lua:316-348`) and the rule read `ctx.var.uri` = nginx `$uri` (decoded, slashes merged, dot segments removed), the same value as the location. Each address that the route sends to `/ngsi-ld/` (`^/v1/datasets/<id>/<slug>/ngsi-ld/(.*)$`, `PathRewrite.pairs`) matches the location (case-insensitive superset). `match_uri_encoded_slash` changes only the router match; `$uri` is decoded. Route host (`apisix.api.host`) does not matter: the location and the rule ignore the host. With `normalize_uri_like_servlet`: Z-2 |
| Y-1 fix: global rule | passed (template, Lua with stubs) | Own LuaJIT harness (`lupa`, PCRE replaced by Python `re`) on the rendered function: 503 without the plugin for `…/ngsi-ld/v1/entities`, upper case, `…/ngsi-ld`, `…/ngsi-ld;x=1/…`; no effect with the plugin, on STA paths and on `/v1/datasets/<id>/apis`. Rendered global rules: `ngsild-require-guard` (`serverless-post-function`) and `strip-forged-identity-headers` (`proxy-rewrite`), no shared plugin, also with NGSI-LD on. `serverless-post-function` is in `default-plugins.yaml` and has no `run_policy` |
| Y-6 fix: slug `ngsi-ld` | passed (template, harness) | `/v1/datasets/<id>/ngsi-ld/Things` and `…/ngsi-ld/` are not blocked. portal-backend paths `/v1/datasets/{id}/<x>/{id}` use UUIDs (controllers), so no management path collides. Dataset ids are UUIDs, slugs `^[a-z0-9]([a-z0-9-]*[a-z0-9])?$`: `[^/]+` covers both |
| Y-3 fix: `part` filter | passed (template) | `enabled: false`: no route, service or plugin `ngsild-contexts-internal` in the script; NGSI-LD on: present. `part` is not in any Admin API payload (the chart writes `plugins` and named fields only) |
| Y-3 fix: no regression of NetworkPolicies | passed (template) | Own renders, `28f4521` (`git archive`) against the working tree: default 57 = 57, production 57 = 57, operators layer identical file, instance layer `try-it-out` 33 = 33; NGSI-LD on: 68, the same as the render of Run 2; `enabled: false`: only `default-deny-scorpio` more than the default |
| Y-3: switch-off of a running installation | failed | Z-1 |
| Missed edge case: Operator settings that remove one line | failed | Z-2 |
| Y-7 fix: tests | passed | Own mutations: location in `httpEnd` instead of `httpSrv`: `test_ngsild_is_off_by_default` fails; no `part` on the plugin of the internal route: `test_ngsild_switched_off_with_the_enabled_value` fails. Rest: Z-3 |
| Edge case: DNS rebinding | passed (template) | `test_ngsild_network_policies` |
| Q22 images and CI jobs | code read only | No Docker; not changed since Run 2 |
| Linkerd variant | code read only | No cluster |

Counts: 8 passed, 3 failed, 4 code read only.

Status of the findings of Run 2:

| Finding | Status |
|---|---|
| Y-1 · Medium | Closed. One Operator setting no longer opens the path: with NGSI-LD off, two lines block it. Rest: Z-2 (Low) |
| Y-2 · Low | Accepted by the developer: the release creates the image versions |
| Y-3 · Low | Closed for a new render. Rest: Z-1 (Low) |
| Y-4 · Low | Deferred, acceptable: the README tells the Operator; a failed delivery shows in the status of the subscription; the port rule belongs to #2547 (`/refine-spec 2547`) |
| Y-5 · Low | Deferred, acceptable: the same for all databases with `embedded: false`; the PostgreSQL namespace is a platform trust zone that already holds the database credentials; proposed work item in section 12 |
| Y-6 · Low | Closed |
| Y-7 · Low | Closed for the rule and the location. Rest: Z-3 (Low) |

##### Findings

**Z-1 · Low · After a switch-off, the internal `@context` route stays in APISIX; the README says it goes away**
Steps: install with NGSI-LD on; set `scorpio.scorpio.enabled: false`; run `helmfile sync`.
Expected: the route, service and plugin config `ngsild-contexts-internal` are removed (README
"Switch NGSI-LD off": "The internal `@context` route … go away with `scorpio.scorpio.enabled:
false`").
Actual (code read): the Job `apisix-static-configuration` only sends `PUT`
(`charts/configuration/templates/configuration.yaml`); no step deletes routes that are no longer
in the values. The objects stay in etcd until an Operator deletes them through the Admin API. The
route matches only the cluster-internal host, allows GET and HEAD and removes the identity headers,
so the effect is small. The NetworkPolicies go away (Helm release). The same is true for every
route of a removed component (platform behaviour). Fix the README text, or delete the objects.

**Z-2 · Low · One Operator setting removes one of the two lines without a warning**
Steps: NGSI-LD off. (a) Set an own server snippet:
`apisix.apisix.rawValues.apisix.nginx.configurationSnippet.httpSrv` (own render: the
`/ngsi-ld/` location is gone, the snippet of the Operator replaces it). (b) Set
`apisix.normalize_uri_like_servlet: true` and send `GET /v1/datasets;a/<id>/<slug>/ngsi-ld/v1/entities`.
(c) Add an own global rule with `serverless-post-function`.
Expected: both lines stay, or the README warns about each setting.
Actual: (a) is not in the README. (b) own harness with the APISIX function
`normalize_uri_like_servlet` (`init.lua:454`): the location does not match the raw `$uri`, the
normalized `ctx.var.uri` is `/v1/datasets/<id>/<slug>/ngsi-ld/v1/entities`, so only the rule
blocks it (`..;` gets 400). (c) is in the README and disables the rule (APISIX merge, Run 2).
Each setting alone leaves one line; (a) or (b) together with (c) opens the path of F-1 again.
With NGSI-LD on and a plugin that did not load, the rule is the only line, and (c) alone opens it.
Workaround: put the location into an own `httpSrv` snippet; do not use (b) and (c).

**Z-3 · Low · No test for a component with only some parts switched off**
Mutation: in `components/networkpolicies/helmfile.yaml.gotmpl` replace `(eq $enabledParts 0)`
with `(lt $enabledParts $switchedParts)` (skip the policies when any part is off).
Expected: a test fails. Actual: the 14 tests pass. Every test render has all parts on, except the
one part of `scorpio`. A later change can remove the policies of, for example, `keycloak` with
`configUserCreation.enabled: false`, and no test finds it. The rule itself is correct today
(renders above). The rendered Lua rule is still checked as text and with Python `re`, not run in
LuaJIT in CI.

##### Missed edge cases (candidates for `/refine-spec`)

- Removal of APISIX objects of a part or component that is switched off (Z-1).
- Operator snippets and URI options that change what the `/ngsi-ld/` lines see (Z-2).

##### Security check

- Permissions: section 6 rules are in the plugin and OPA (other work items). Scorpio ingress only
  from APISIX, NiFi and config adapter: passed (template). Direct path with NGSI-LD off: passed
  (template, code read of nginx and APISIX 3.18.0, Lua with stubs), two lines; Z-2 for Operator
  settings. Not checked on a running nginx.
- Input: the location and the rule match the normalized, decoded URI in any case; `;`, `%2F`,
  `//`, `..` and case tried: passed (code read, harness). Internal `@context` route GET and HEAD
  only, identity headers removed: passed (template). Deny routes on all public hosts: passed
  (template). Not checked: absolute-form targets through the public ingress.
- Errors and logs: the location answers the nginx 503 page without detail (`server_tokens off`:
  `openresty` without a version; other APISIX answers already send `APISIX/<version>`, because
  `enable_server_tokens` is `true` on `develop`), the rule a 503 without detail: passed. No new
  log output.
- Defaults: NGSI-LD off, the location and the global rule present by default, history on (D-e),
  anonymous lifetime `PT1H`, `maxJoinLevel` 1, `RESOLVE_TARGETS=true`, egress policy on: passed.
- Secrets and URLs: database password from a generated Secret, no secret in values or images:
  passed. External database: Y-5 (deferred).
- TR-03187: AR-16 met in the templates (NetworkPolicies without regression; not on a cluster);
  W-16 second line present (Y-4 deferred); CT-1 to CT-5 and CT-8 met in the Dockerfiles, code
  read (images not built). ADR 043 (Kafka SASL/SCRAM) not met: deviation 3, Q10 open.

##### Recommendation

Ready for review: yes. No Critical or High finding is open; Y-1 (Medium) is closed. Z-1 to Z-3 are
Low: Z-1 is a README text, Z-2 a README note (or a test that reads the rendered server snippet of
an environment), Z-3 a test. Tell the security team about Z-2 in the MR (Secure Development Guide,
section 4: plugin mechanism, F-1 history). Note for the merge, as in Run 2: merge the platform
branch first; `feat/ngsild-release-images` still has the lock `ngsi-ld-guard-locks` (R-46 is not
in that branch).

Tests run: `pytest tests/test_environments_config.py` 14 passed (also with mutation M9: 14
passed; mutations M2 and M16: the named test fails; files restored, `git diff HEAD` hash the same
before and after); own renders of `28f4521` and of the working tree (default, production,
operators layer, instance `try-it-out`, NGSI-LD on, on with production profile, `enabled: false`,
own `httpSrv`); Kyverno base on the dev render with `scorpio` (pass 607, fail 0) and base +
production on the production render (pass 684, fail 0, skip 10 by PolicyExceptions); `SKIP=prettier
pre-commit run --files` on the 32 changed and untracked files: all hooks passed (prettier
skipped, no Node.js); own LuaJIT harness on the rendered rule and on `normalize_uri_like_servlet`
of APISIX 3.18.0. No environment file changed.

#### Run 2 — 2026-10-20 (after the fixes of F-1 to F-6)

**Date:** 2026-10-20 · **Commit:** not committed; civitas-core-deployment `28f4521a` + working
tree of `feat/397-scorpio-ngsild`, civitas-core-platform `d11e75ae` + working tree of
`feat/ngsild-release-images` · **Checked by:** Claude (verify sub-agent, second run) for
linneweber@kernblick.de

| Check | Result | Evidence |
|---|---|---|
| AC-1 | passed (deployment part) | `test_ngsild_is_off_by_default`; own default render: no Scorpio, no database `ngsild`, no plugin list, no NGSI-LD variables |
| AC-2 | passed (configuration) | `test_ngsild_on_with_the_platform_database`, `test_ngsild_with_external_database_and_history_off` |
| AC-2 | code read only (runtime) | No cluster |
| Edge case: Operator switches NGSI-LD off with released NGSI-LD Datasets (F-1 fix) | passed (template, Lua with stubs) | Global rule `ngsild-require-guard` is in the renders with NGSI-LD off, on and `enabled: false`, next to `strip-forged-identity-headers` (no shared plugin). Own LuaJIT harness on the rendered function: 503 for `…/ngsi-ld/v1/entities`, the upper-case form and `…/ngsi-ld/` without the plugin; no effect with the plugin, on `…/ngsi-ld` without a slash (the route maps it to `/not-found`), on STA paths and on a nil URI. Limits: Y-1 |
| F-1 fix on APISIX (phases, reload, rollout) | code read only | APISIX 3.18.0: the rewrite phase of the global rules runs after the route match and before all route plugins, also when no route matches (`init.lua:853`, `910`). `plugin.get` reads the hash of the plugins that the worker loaded; a plugin whose file is missing is not in it (`plugin.lua:194-200`, `957`). The plugin list in etcd (`/plugins`: reload API, mixed old and new pods) gives the same result, so both directions fail closed. The config adapter writes no NGSI_LD route without `ngsi-ld-guard` (`NgsiLdGuardConfig.applyTo`). No APISIX run |
| Missed edge case: a second global rule with `serverless-pre-function`, or servlet URI normalization | failed | Y-1 |
| Missed edge case: STA or OWS named API with the slug `ngsi-ld`, NGSI-LD off | failed | Y-6 |
| F-5: `scorpio.scorpio.enabled: false` | passed (template) | `test_ngsild_switched_off_with_the_enabled_value`; own render: no Scorpio Deployment, Service and ServiceAccount, no plugin, no NGSI-LD variables. Rest of the half state: Y-3 |
| F-4: external database | passed (template, code read) | `db-ngsild` is generated in the Scorpio and PostgreSQL namespaces with `helm.sh/resource-policy: keep`. The generator reads the Scorpio namespace first (order of `componentNamespaces`) and keeps existing values (`secrets-generator/templates/_helpers.tpl:52-64`), so the patched password stays. Y-5 |
| F-2: image tags | failed | Y-2 |
| F-3: notification ports | failed | Y-4 |
| F-6: texts of the plugin image | passed | `images.yaml`, README, init container comment, platform `Dockerfile` and README say that the init container runs `cp` once |
| Edge case: DNS rebinding | passed (template) | `test_ngsild_network_policies` |
| Q23 Scorpio patch | not run again | Patch, `Dockerfile` and README of `scorpio/` are older than the Maven build of Run 1 |
| Q22 images and CI jobs | code read only | No Docker |
| Linkerd variant | code read only | No cluster |

Counts: 7 passed, 4 failed, 4 code read only, 1 not run again.

Status of the findings of Run 1:

| Finding | Status |
|---|---|
| F-1 · Critical | Closed for the default configuration. Two Operator settings open the path again: Y-1 |
| F-2 · Medium | Closed: one version for all platform images, set at release. Rest: Y-2 (Low) |
| F-3 · Medium | Closed for #397: the README tells the Operator. Rest: Y-4 (Low, spec gap of #2547) |
| F-4 · Medium | Closed. Rest: Y-5 (Low) |
| F-5 · Low | Closed for APISIX, portal and config adapter. Rest: Y-3 (Low) |
| F-6 · Low | Closed |

##### Findings

**Y-1 · Medium · Two Operator settings switch off the global rule `ngsild-require-guard` without a warning**
Steps: (a) add an own global rule that also uses `serverless-pre-function` (for example through
the Admin API), or (b) set `apisix.normalize_uri_like_servlet: true`. Switch NGSI-LD off with a
released NGSI-LD Dataset. Send `GET <named API>/ngsi-ld/v1/entities`, for (b)
`GET <named API>/ngsi-ld;x=1/v1/entities`.
Expected: 503.
Actual (APISIX 3.18.0 code read; (a) also run in LuaJIT with the original function
`merge_global_rules`, `plugin.lua:1478-1512`): (a) APISIX merges all global rules into one. A
plugin that is in two global rules is removed from both, with only an error line in the log. The
merged set was `limit-count,proxy-rewrite`: the guard rule did not run. (b) The rule reads
`ngx.var.uri`, which keeps `;x=1`. The router and `proxy-rewrite` use the normalized
`ctx.var.uri` (`init.lua:787-796`), so the route sends `/ngsi-ld/v1/entities` to Scorpio, and the
rule does not match (own harness: no exit). In both cases the path of F-1 is open again. The
defaults are not affected: the deployment has no other global rule with `serverless-pre-function`,
and the option is off. The README asks the Operator to add a global rule for rate limiting, but
does not say that an own rule must not use `serverless-pre-function`. No test covers it.
Workaround: do not use these settings. A case for the security team: when it occurs, the
consequence is the same as F-1.

**Y-2 · Low · The tags `v1.3.0` of the two new images do not exist; with NGSI-LD on, APISIX does not start**
Steps: request the manifests `.../ngsi-ld-guard:v1.3.0`, `.../scorpio:v1.3.0` and
`.../config-adapter:v1.3.0` from `registry.gitlab.com` (anonymous token).
Expected: the images exist, or the README gives the full effect.
Actual: 404, 404, 200. The tag rule is now correct. But the plugin image is an init container of
APISIX: when it cannot be pulled, no new APISIX pod starts, so all routes are affected, not only
NGSI-LD. The README says only "set the tags of a pipeline build". NGSI-LD is opt-in, and the
release sets the tags.

**Y-3 · Low · With `enabled: false`, the NetworkPolicies and the internal `@context` route stay**
Steps: render with the component `scorpio` and `scorpio.scorpio.enabled: false`.
Expected: NGSI-LD off keeps nothing that only NGSI-LD needs, except the database (AC-45).
Actual: the route `ngsild-contexts-internal` (portal-backend `/v1/contexts/*` without
authentication on the host `apisix-gateway.<namespace>.svc.cluster.local`) and the NetworkPolicies
`scorpio`, `scorpio-egress`, `default-deny-scorpio`, `kafka-allow-scorpio`,
`postgres-allow-scorpio` and `authz-repo-allow-config-adapter` (config adapter to
authz-repository), with the Linkerd variants, stay. The repository collects these files for every
component in the list. Workaround: README step 2 (remove the component).

**Y-4 · Low · Notification targets on ports other than 80 and 443 (rest of F-3)**
The README now tells the Operator to add an egress policy. The portal and the plugin still accept
every port, so a Data Owner can create a subscription that Scorpio cannot deliver. The failure
shows in the status of the subscription. Spec gap, candidate for `/refine-spec 2547` (proposal in
section 12).

**Y-5 · Low · External database: the password of the Operator also goes into the PostgreSQL namespace**
Steps: external database; patch `db-ngsild` in the Scorpio namespace as the README says; run
`helmfile sync`.
Actual (code read): the generator writes the same data into all `componentNamespaces`, also into
the PostgreSQL namespace, which does not need it with `embedded: false`. The credential of an
external system is then in one more namespace.

**Y-6 · Low · With NGSI-LD off, a named API with the slug `ngsi-ld` gets 503**
Steps: NGSI-LD off. An STA named API with the slug `ngsi-ld` (allowed:
`NamedApiAllowedSlugValidator`, shape `^[a-z0-9]([a-z0-9-]*[a-z0-9])?$`, not reserved). Send
`GET /v1/datasets/<id>/ngsi-ld/Things`.
Expected: the STA answer. Installations with NGSI-LD off do not change (section 5, "Upgrade").
Actual (own harness): 503, because the rule finds `/ngsi-ld/` at every position of the path. For
OWS, the form with the trailing slash also gets 503. Workaround: use a different slug.

**Y-7 · Low · The template test checks the text of the rule, not its behaviour**
`_assert_ngsild_fails_closed_without_guard` checks substrings only. A mutation such as
`if not require("apisix.plugin").get("ngsi-ld-guard") then return end` passes it (code read). The
LuaJIT harness of the developer is not in the repository and not in CI.

##### Missed edge cases (candidates for `/refine-spec`)

- Operator global rules and URI options that disable the rule (Y-1).
- A named API slug that is the same as the NGSI-LD path segment (Y-6).
- One port rule for notification targets in portal, plugin and egress policy (Y-4, #2547).

##### Security check

- Permissions: the rules of section 6 are in the plugin and OPA (other work items). Scorpio
  ingress only from APISIX, NiFi and config adapter: passed (template). Direct path with NGSI-LD
  off: passed in the default configuration (template, Lua with stubs); Y-1 for two Operator
  settings. An NGSI_LD route without the guard while the plugin is loaded: the config adapter does
  not write it (code read).
- Input: internal `@context` route GET and HEAD only, identity headers removed: passed (template).
  Deny routes on all public hosts: passed (template). Not checked: requests with an absolute-form
  target (`GET http://apisix-gateway.../v1/contexts/x`) through the public ingress.
- Errors and logs: deny routes answer a generic 404, the global rule a 503 without detail: passed.
  No new log output.
- Defaults: NGSI-LD off, global rule always present, history on (D-e), anonymous lifetime `PT1H`,
  `maxJoinLevel` 1, `RESOLVE_TARGETS=true`, egress policy always on: passed.
- Secrets and URLs: database password from a generated Secret, no secret in values or images:
  passed. External database: Y-5.
- TR-03187: AR-16 met in the templates (not on a cluster); W-16 second line present (Y-4 is
  function); CT-1 to CT-5 and CT-8 met in the Dockerfiles, code read (images not built); CT-2 Trivy
  job present, not run. ADR 043 (Kafka SASL/SCRAM) not met: deviation 3, Q10 open.

##### Recommendation

Ready for review: yes. No Critical or High finding is open. F-1 is closed for the default
configuration. Before the merge, decide on Y-1 (a README note, or a rule that shares no plugin
with rules of the Operator and reads the normalized URI), and involve the security team for Y-1
(Secure Development Guide, section 4). Y-2 to Y-7 are Low. Note for the merge: merge the platform
branch first; the plugin in `feat/ngsild-release-images` still uses the lock
`ngsi-ld-guard-locks` (R-46 is not in that branch).

Tests run: `pytest tests/test_environments_config.py` 14 passed; own renders (off, on, `enabled:
false`, external database); Kyverno base on the dev render with `scorpio` (pass 607, fail 0) and
base + production on the production render (pass 684, fail 0); pre-commit (prettier skipped, no
Node.js) on all tracked files and with `--files` on the changed and untracked files: all hooks
passed; own LuaJIT harness (`lupa`) on the rendered rule and on `merge_global_rules` of APISIX
3.18.0; registry manifest check of the image tags. No environment file changed.

#### Run 1 — 2026-10-20 (before the fixes)

**Date:** 2026-10-20 · **Commit:** not committed; civitas-core-deployment `28f4521a` + working
tree of `feat/397-scorpio-ngsild`, civitas-core-platform `d11e75ae` + working tree of
`feat/ngsild-release-images` · **Checked by:** Claude (verify sub-agent) for linneweber@kernblick.de

| AC | Result | Evidence |
|---|---|---|
| AC-1 | passed (deployment part) | `test_ngsild_is_off_by_default`; render with NGSI-LD off differs from `28f4521` only in the deny routes and the unique ingress hosts. UI and the stage block are #2543, not checked here |
| AC-2 | passed (configuration) | `test_ngsild_on_with_the_platform_database`, `test_ngsild_with_external_database_and_history_off`: one `Database` `ngsild`, role without superuser and `CREATEDB`, Scorpio env points to it |
| AC-2 | code read only (runtime) | No cluster. Scorpio creates a database only for a named tenant (`ConnectionManager.java:283`); the role cannot do it |
| Edge case: DNS rebinding | passed (template) | `test_ngsild_network_policies`; CNI behaviour not checked |
| Edge case: Operator switches NGSI-LD off with released NGSI-LD Datasets (section 8, AC-45) | failed | F-1 (missed edge case) |
| Q23 Scorpio patch | passed | SHA-256 of the source matches the Dockerfile; `git apply` clean; Dockerfile `mvn` command: BUILD SUCCESS, `CivitasJsonldContextTest` 5/5; against the unpatched source 5/5 fail |
| Q22 images and CI jobs | code read only | No Docker: images not built, CI jobs and `resty` tests not run; CI YAML parses |
| Linkerd variant | code read only | No cluster |

##### Findings

**F-1 · Critical · Switching NGSI-LD off removes the guard plugin but leaves the NGSI-LD routes and Scorpio**
Steps: install with the component `scorpio`; release an open Dataset A and a private Dataset B,
both with NGSI-LD. Remove `scorpio` from the components (README "Switch NGSI-LD on") and run
`helmfile sync`. Send anonymous `GET <named API of A>/ngsi-ld/v1/entities?idPattern=.*`.
Expected: the request fails closed (404 or 503); entities of B stay invisible.
Actual (code read, not run on a cluster): APISIX gets no explicit plugin list and no plugin
volume, so `ngsi-ld-guard` is not loaded. APISIX 3.18 with etcd skips unknown plugins in route
checks (`apisix/plugin.lua:1308`) and runs only loaded plugins (`plugin.lua:577-583`). The routes
of the config adapter stay in etcd with OIDC and OPA but without the guard. Helmfile does not remove
the release `scorpio-scorpio` and its NetworkPolicies, because the component is not in the state.
APISIX then proxies to Scorpio without the Dataset prefix rules: one shared broker tenant, so
entities of all Datasets are visible (writes too, for clients with write Permissions). The same
half state occurs with `scorpio.scorpio.enabled: false` (see F-5). No test covers the switch-off.
This is a case for the security team (Secure Development Guide, section 4).

**F-2 · Medium · The two new images use the mutable tag `develop`**
Steps: read `components/scorpio/images.yaml` and `components/apisix/images.yaml`.
Expected: pinned tags (Deployment Requirements, "Version Management"), the same version as the
other platform images (`v1.3.0`). Actual: `develop` with `imagePullPolicy: IfNotPresent`; digest
empty. Nodes can keep an old plugin or broker, and the platform images `v1.3.0` have no NGSI-LD
code. Known (section 12, deviation 2), but not met on the branch.

**F-3 · Medium · Egress allows notifications only on ports 80 and 443; the allowlist accepts any port**
Steps: allowlist entry `https://hooks.example.org:8443`, create a subscription with that target.
Expected: either the portal and the plugin reject the port, or Scorpio delivers. Actual (code read):
the plugin accepts ports 1-65535 (`rules.lua:2286-2356`), `scorpio-egress` admits 80 and 443 only;
Scorpio cannot deliver, and nobody tells the Data Owner. Missed edge case, candidate for
`/refine-spec`. Workaround: the Operator adds an egress policy.

**F-4 · Medium · External database: the README says "provide the Secret yourself", but the platform generates it**
Steps: set `databases.ngsild.embedded: false` as in the README; render.
Expected: no generated `db-ngsild`, or a README that says how to set the password. Actual: the
secrets component renders `db-ngsild` with a random password in the Scorpio and PostgreSQL
namespaces. A Secret that the Operator creates first blocks the Helm release (no Helm ownership,
code read); a generated one has the wrong password. Workaround: edit the generated Secret.

**F-5 · Low · `scorpio.scorpio.enabled: false` with the component in the list gives a half state**
Code read: APISIX, portal and config adapter test only `has "scorpio" .Values.components`. Scorpio
is not installed, but the portal offers NGSI-LD and the routes point to a missing broker.

**F-6 · Low · The plugin image is run, not only copied**
The comments say "never run", but the init container runs `/bin/sh` and `cp` of the alpine image
(busybox and `apk` stay in the image). Text only; the image is pinned by digest and scanned.

##### Security check
- Permissions: section 6 rules are in the plugin and OPA (other work items). Scorpio ingress only
  from APISIX, NiFi, config adapter: passed (template). Direct path with NGSI-LD off: F-1.
- Input: internal `@context` route GET and HEAD only, identity headers removed: passed (template).
  Deny routes on every public host with a `/v1/*` route to portal-backend: passed (template). Not
  checked: requests with an absolute-form target (`GET http://apisix-gateway.../v1/contexts/x`)
  through the public ingress.
- Errors and logs: deny routes answer a generic 404: passed. No new log output.
- Defaults: NGSI-LD off, history on (D-e), anonymous lifetime `PT1H`, `maxJoinLevel` 1,
  `RESOLVE_TARGETS=true`, egress policy always on: passed.
- Secrets and URLs: database password from a generated Secret, no secret in values or images:
  passed. External database: F-4.
- TR-03187: AR-16 met in the templates (not on a cluster); W-16 second line present (F-3 is
  function); CT-1 to CT-5 and CT-8 met in the Dockerfiles, code read (images not built); CT-2 Trivy
  job present, not run. ADR 043 (Kafka SASL/SCRAM) not met: deviation 3, Q10 open, platform Kafka
  has no authenticated listener.

##### Recommendation
Ready for review: no — F-1 is Critical and open. Note for the merge: the plugin image of
`feat/ngsild-release-images` (base `d11e75ae`) still has the shared-dict lock; R-46 (no lock) is
not committed yet.

Tests run: `pytest tests/test_environments_config.py` 13 passed; Kyverno base on the dev render
with `scorpio` (pass 607, fail 0) and base + production on the production render (pass 684, fail
0); pre-commit (prettier skipped, no Node.js): all hooks passed, also `helmfile lint` with
`scorpio` on.

### civitas-core-platform#2542

| AC | Result | Evidence |
|---|---|---|
| AC-3 | passed, with finding | `NgsiLdContextControllerTest#servesCacheableJsonLd`, `NgsiLdContextServiceTest#buildsContext`; anonymous path in `application.yaml:180` (code read). F-6 |
| AC-4 | passed, with finding | `NgsiLdContextServiceTest#rejectsDraftVersion`, `#rejectsUnknownVersion`, `#rejectsInvalidUrn`. F-6 |

### civitas-core-platform#2543

| AC | Result | Evidence |
|---|---|---|
| AC-1 (portal switch) | passed, with finding | `DataSinkServiceTest#shouldRejectNgsiLdSinkWhenDisabled`, `DataSetServiceTest#rejectsNewNgsiLdApiWhenDisabled`, `UserControllerTest#reportsNgsiLdFeatureOff`, `use-platform-features.test.ts`. F-5 |
| AC-5 | passed (unit) | `PutNgsiLdEntityTest#onTrigger_withAPlainKey_buildsAnNgsiLdUrnInTheDataset`, `#onTrigger_withAnIdOfAnotherDataset_putsItIntoThisDataset`, `NgsiLdIdsTest`; integration not run |
| AC-6 | partly | `PutNgsiLdEntityTest#onTrigger_withAnUnknownField_routesOnlyThatRecordToFailure`, `#onTrigger_withMultiStatus_routesEachRecordByItsEntityId`. F-9 |

### civitas-core-platform#2544

| AC | Result | Evidence |
|---|---|---|
| AC-7 | passed (unit) | Lua `test_path_query.lua`, Rego `test_ngsi_ld_endpoints_require_their_permissions`; integration not run |
| AC-8 | passed (Rego) | Rego reader-blocked and other-Dataset tests; no E2E with a logged-in blocked user (F-13) |
| AC-9 | passed (Rego, unit) | `open_data_test.rego` |
| AC-10 | passed (unit) | Lua path prefix tests (`test_path_query.lua:33-46`) |
| AC-11 | passed (unit) | Lua `idPattern` tests (AC-11) |
| AC-12 | passed (unit) | Lua `endpoints: blocked endpoints are 403`; F-13, F-15 (401 for anonymous) |
| AC-13 | passed (unit) | `ApisixSagaHandlerTest$NgsiLdNamedApi#shouldBuildNgsiLdRouteBody`; plugin removes the header (`ngsi-ld-guard.lua:711`, code read) |
| AC-39, AC-40 | passed (unit) | Lua tests (AC-39, AC-40) |
| AC-41 | passed (unit) | Lua `test_responses.lua`; F-15 (GeoJSON) |
| AC-42 | passed (unit) | Lua tests (AC-42) |

#### Run 9 — context backend (D11 to D16, design 11.11) and D10 (2026-10-22)

**Date:** 2026-10-22 · **Commit:** cb995bf2 + uncommitted working tree · **Checked by:** Claude (verify sub-agent) for linneweber

Live checks: dev environment (`--authz=full`, unpatched Scorpio image, without GeoServer). The
verifier made its own Datasets and Data structures and deleted them after the checks. The store
of the context backend was empty at the end.

| AC or design item | Result | Evidence |
|---|---|---|
| AC-7 | passed | Live: query on P gives 3 entities, all with the prefix of P, `NGSILD-Results-Count: 3`; Lua, Rego |
| AC-8 | passed | Live: anonymous on private W 401; logged-in user without Permission: Rego tests only (no live user made) |
| AC-9 | passed | Live: anonymous query on open P 200, 3 entities |
| AC-10 | passed | Live: ID of W through the API of P 404, the same as an unknown ID of P |
| AC-11 | passed | Live: `idPattern=^urn:ngsi-ld:<P>:x\|.*` 400 |
| AC-12 | passed | Live: `/csourceRegistrations`, `/entityMap/x`, `GET`, `POST /jsonldContexts`, `DELETE /jsonldContexts/{own id}` with login 403; anonymous 401; own context ID 200; context ID of another Dataset 404 (anonymous and with login); unknown ID 404 (smoke 5a) |
| AC-13 | passed | Live: `NGSILD-Tenant: evil2544` → 200 with the 3 entities of P; no database with this name in the broker database |
| AC-39 | passed | Live: `/types?details=true` lists only `Spot`, `entityCount` 3 (W has 1) |
| AC-40 | passed | Live: `/attributes?details=true`: `refSpot` 2, `temperature` 3, counts of P only |
| AC-41 | passed | Live: `join=inline` embeds P:2; the Relationship to W:1 keeps only `object`; `join=flat` has no entity of W |
| AC-42 | passed | Live: `joinLevel=2` 400 (maximum 1) |
| AC-3 (source changed, D11) | passed | Live: context of open P anonymous 200; context of private W anonymous 401, with login 200 |
| AC-4 | passed | Smoke 5a (2026-10-22, developer): Draft version 404; `NgsiLdContextService` gives no document for a version that is not AVAILABLE, so the publish fails (`DataSetSagaPublisher#resolveContext`) |
| C12 read listener | passed | Live: GET and HEAD only, all other methods (PUT, DELETE, POST, MKCOL, PROPFIND, OPTIONS, COPY, MOVE, TRACE) 405; root 404 (no listing); folder 404; `../`, `%2e%2e/`, `..%2f` 400 |
| C12 write listener | passed, with finding | Live: PUT and DELETE without or with wrong credentials 401; GET of a document, MKCOL, PROPFIND, MOVE, COPY, POST 405; `DELETE /` 405; path traversal in PUT 400; listing only of `/`. MockWebServer unit tests `ContextStoreClientTest`. K-4 |
| C13 payload | passed | `DataSetSagaPublisherTest`, `NgsiLdSinksTest`; live: the folder holds the document of each entity type after release |
| C3, NiFi URL, `ScorpioClient` | passed | `NgsiLdContextUrlsTest`, `ApisixSagaHandlerTest`, `NgsiLdSinkStageTest`, `NgsiLdSagaHandlerTest`; live: reads and writes through the plugin load the document from the folder |
| C10 removed | passed | Live: `GET /v1/contexts/{id}` on portal-backend without token 401; through APISIX 404 (deny route, smoke 5a) |
| D13 order | passed | `NgsiLdBpmnTest#createProvisionsAndPrunesBeforeRouteAndPipelines`, `#createFailedProvisionDeletesTheFolderAndCreatesNoRoute`, `#createFailedPruneDeletesTheFolderAndCreatesNoRoute`, `#createFailedRouteDeletesTheFolder`; live: folder present when the release ends |
| D14 missing document | passed | Live: document of Q deleted → context through the API 502, error log line in APISIX (Dataset ID and context ID only); RECONCILE does not write it again. A broker write with this context still gave 201: Scorpio has it in its cache (11.11, expected) |
| RECONCILE (D14) | passed | Live: folder of an unknown UUID deleted after 25 s; folder of a Draft Dataset deleted after one interval; folders of released P and Q kept; names that are no UUID kept. `NgsiLdSagaHandlerTest` (reconcile) |
| Unrelease, release again, delete | passed | Live: folder gone after unrelease, back after the second release, gone after unrelease and delete; entities of P and Q gone in Scorpio after delete |
| `@context` of another Dataset | passed | Live: write in Q with the context URL of P 400 "@context is not a context of this dataset"; GET of the context ID of P on the API of Q 404; `..%2F` and `../` in the context path 403 |

#### Findings

**K-1 · Medium · A failed unrelease deletes the `@context` folder of a Dataset that stays released**
Steps: unrelease a released NGSI-LD Dataset while `DELETE_ROUTE` (or `DELETE_PIPELINES`) fails ·
Expected: D11 point 4: the folder is deleted only after the route and the Pipelines stopped ·
Actual: `dataset-unrelease.bpmn:93,95` go on to `PAUSE` after an error, and `PAUSE` deletes the
folder (`NgsiLdSagaHandler.java:218`). portal-backend then sets the Dataset back to AVAILABLE
(`DataSetService#handleSagaFailed`, case UNRELEASE). The route stays, the documents are gone:
the named API gives 502 for the `@context`, and broker writes fail when the Scorpio cache
expires. RECONCILE does not write them again (D14). Workaround: unrelease and release again.
`NgsiLdBpmnTest#unreleasePausesEvenWhenRouteDeletionFailsAndReportsFailure` shows the path; no
test checks the folder. Code read; not done live (a failed route delete cannot be forced in the
dev environment).
Status Run 10: fixed (`PAUSE_SUBSCRIPTIONS`, unit tests; normal path live).

**K-2 · Medium · Missed edge case: RECONCILE can delete the folder of a Dataset in its release**
Steps: release an NGSI-LD Dataset while authz-repository is behind (for example after a restart,
Kafka lag) and a RECONCILE run starts between `PROVISION` and the update of authz-repository ·
Expected: the folder of a Dataset that becomes AVAILABLE stays ·
Actual: `ContextReconciler.java:66-67` deletes each folder whose status in authz-repository is not
AVAILABLE. The release saga is not checked. The Dataset is then released without documents
(502, failed writes as in K-1), and the repair is unrelease and release. The subscription part of
RECONCILE repairs itself in the next run; the folder part does not. In the dev environment
authz-repository had AVAILABLE 72 ms before the folder was written, so the window was not seen
live. Code read. Candidate for `/refine-spec` (for example: keep a folder that is younger than one
interval, or keep a folder of a Dataset with a pending saga).
Status 2026-10-22: spec refined, D17 (grace period, default `PT5M`); to build in #2544.

**K-3 · Low · The 502 for a missing `@context` has the title "response could not be checked"**
Steps: GET `…/jsonldContexts/{id}` when the document is missing on the backend · Expected: a title
that names the `@context` · Actual: `{"title":"response could not be checked","detail":"the
@context could not be loaded",…}` (`ngsi-ld-guard.lua:1352`, default title of 502 at line 198).
Status Run 10: fixed (title "@context not available", live).

**K-4 · Low · Tests of the test approach 11.11 not made**
The integration test of `ContextStoreClient` against NGINX in Testcontainers and the NetworkPolicy
test are not there (section 12, "Not done"; the NetworkPolicy belongs to
civitas-core-deployment MR !378). The unit tests with MockWebServer and the live checks above
cover the behaviour of the listeners in the dev environment.
Status Run 10: fixed for the platform (`ContextStoreClientIT` 5/5); the NetworkPolicy test stays open in !378.

**K-5 · Low · The diagram of `dataset-create.bpmn` shows the old order**
The wiring is correct (D13, `NgsiLdBpmnTest`); the diagram layout is not (section 12, "Not done").
Status Run 10: fixed.

Not a finding of #2544: subscription checks of the smoke test fail with the unpatched Scorpio
image (Q23). `realm-export.json` in the working tree (NiFi client description of 334 characters)
breaks the Keycloak import on a new database; it is not part of #2544.

#### Automated tests

Lua `t/run.lua` in `apache/apisix:3.17.0-debian`: 140 passed, 0 failed. Rego `opa test policy lib
providers test data`: 501/501. config-adapter `mvn -o verify -DskipITs`: api 692, ngsild 99,
flowable 169, apisix 195, nifi 579, all passed. portal-backend `mvn -o test` (portal-model
`1.0.0-ctx2544-SNAPSHOT`): 1344 tests, 0 failures. Integration tests of portal-backend and
config-adapter (Testcontainers) not run.

#### Security check

- Permissions (section 6, rows read and `@context`): passed. Allowed and blocked in Rego and Lua;
  live: anonymous on private 401, anonymous on open data 200, blocked endpoints 403 or 401, context
  ID of another Dataset 404. The read listener has no authorization of its own; only the
  NetworkPolicy (civitas-core-deployment !378, not checked here) keeps other pods out.
- Input: passed. Dataset ID (UUID) and context ID (`NgsiLdContextId`) are checked before a URL is
  made (`NgsiLdContextUrls`); NGINX rejects `..` in all forms (400); the plugin rejects `%` and `\`
  in the path.
- Errors and logs: passed. Store errors carry the status code only; the password is not in
  `toString` or in the logs (0 hits in the config-adapter log); the D14 log line has no secret.
  Title text: K-3.
- Defaults: passed. No default URL or credentials for the store; the handler needs all three
  values; NGINX has no listing on the read listener and a method list on each listener.
- Secrets and URLs: passed. The dev password is in the dev `htpasswd` and compose file only, marked
  DEV ONLY; no secret in a URL.
- TR-03187 (W-1, W-3, W-12, AR-16 for this part): passed in the dev environment; AR-16 for the
  listeners depends on the NetworkPolicies of civitas-core-deployment !378 (not checked).

#### Recommendation

Ready for review: yes — no Critical and no High finding. K-1 and K-2 are Medium: they can leave a
released Dataset without its `@context` documents, with unrelease and release as the repair. Fix
them before the release or accept them with an operator note. The security architect must still
review the new component (section 7, Q9 conditions).

#### Run 10 — fixes of Run 9 (2026-10-22)

**Date:** 2026-10-22 · **Commit:** cb995bf2 + uncommitted working tree · **Checked by:** Claude (verify sub-agent) for linneweber

Scope: the fixes of section 12, #2544, "Fixes after Run 9": K-1, D17 (K-2), K-3, K-4, K-5 and
deviations (8) to (11); the ACs and edge cases of #2544 again, short, for regressions. Live
checks: dev environment (`--authz=full`, unpatched Scorpio image, without GeoServer). The
verifier built the config-adapter from the working tree, recreated only the container
`civitas-config-adapter` (`docker compose up -d --build --no-deps config-adapter`, compose values
unchanged, so the grace period is the default `PT5M`) and restarted only `civitas-apisix`, so that
the plugin of the working tree is loaded. It made one Data structure and one open Dataset with an
NGSI-LD Data storage (no Pipeline) and deleted both after the checks. The store of the context
backend was empty at the end.

| AC, edge case or fix | Result | Evidence |
|---|---|---|
| AC-7, AC-9 | passed | Live: anonymous query on the open Dataset with the `Link` of its named API 200 (`[]`); the core context as `Link` 400 (D1); Lua, Rego |
| AC-8, AC-10, AC-11, AC-39 to AC-42 | passed | Lua 140/140, Rego 501/501; live: `idPattern=.*` 400, `joinLevel=2` 400, `/types` 200 with the ID of the Dataset |
| AC-12 | passed | Live: `/csourceRegistrations` and `GET /jsonldContexts` anonymous 401; context ID of another folder 404 |
| AC-13 | passed | Live: `NGSILD-Tenant: evil2544` → 200 |
| AC-3 (D11) | passed | Live: `@context` of the open Dataset anonymous 200 from the folder |
| AC-4 | passed | Unit tests unchanged (portal-backend 1358/1358); not done live again |
| Release and unrelease (D11, D13) | passed | Live: folder after release; unrelease ran `operation=PAUSE` (log) and deleted the folder; delete of the Dataset 204 |
| K-1 (normal path) | passed | Live: see the row above. `NgsiLdBpmnTest#unreleasePausesAfterRouteDeletion` |
| K-1 (failed earlier step) | passed (unit) | `NgsiLdBpmnTest#unreleaseKeepsTheContextFolderWhenRouteDeletionFailsAndReportsFailure`, `#…WhenPipelineDeletionFails…` (`PAUSE_SUBSCRIPTIONS`, `publish-failure`, `failedStep` kept); `NgsiLdSagaHandlerTest#pauseSubscriptions_afterAFailedUnreleaseStep_keepsTheContextFolder`, `#pauseSubscriptions_whenScorpioFails_failsAndKeepsTheContextFolder`. Code read: the field `operation` is an `Expression` that `SagaStepDelegate` resolves with the execution, and `sagaError` is set only by a failed step of the same process. Not done live: a failed route delete cannot be forced without a stop of APISIX |
| `dataset-delete.bpmn` not changed | passed (code read) | `DataSetService#deleteById` rejects an AVAILABLE Dataset, and a failed delete saga does not change the status to AVAILABLE. So `UNPROVISION` never deletes the folder of a released Dataset |
| D17 grace period (edge case "RECONCILE runs during a release") | passed | Live: a folder with a UUID name that no Dataset has, written at 21:42:56 through the write listener: kept by the RECONCILE runs at 21:43:50 to 21:47:50 (age up to 4 min 54 s, debug log "kept"), deleted at 21:48:50 (age 5 min 54 s, "deleted: not released"). The folder of the released Dataset was kept. `NgsiLdSagaHandlerTest` (young kept, old deleted, no or unreadable time kept, shorter grace), `NgsiLdSettingsTest` (missing → `PT5M`, zero allowed, invalid or negative → start fails), `ContextStoreClientTest` |
| D17 `mtime` of the folder | passed | Live: the JSON listing gives `mtime` in GMT (RFC 1123), also with `TZ=Europe/Berlin` in the adapter (the handler uses `Clock.systemUTC()`). The `mtime` of a folder changes when a document is written in it, when a document is written again (NGINX renames the temporary file into the folder) and when a document is deleted. `PROVISION` deletes the folder first, so the time is the time of the release |
| D17 edge cases | passed, with findings | Clock of NGINX ahead of the adapter or a time in the future: the folder stays longer (safe side). Clock of NGINX behind by more than the grace period: the K-2 window opens again (no note for the Operator, L-2). `PT0S` turns the protection off (deviation 9, L-2). Very large values: L-1. Listing and delete are not one operation: L-3 |
| K-3 | passed | Live: document removed → `GET …/jsonldContexts/{id}` 502 `{"title":"@context not available","detail":"the @context could not be loaded"}`, APISIX error log line with Dataset ID and context ID only; document written again → 200. Lua `test_handlers.lua` |
| K-4 | passed | `ContextStoreClientIT` 5/5 (NGINX of D15 in Testcontainers, `nginx.conf` and `htpasswd` of the dev environment): PUT and read, listing with `mtime`, DELETE with `Depth: infinity`, 401 without and with wrong credentials. The NetworkPolicy test stays open in civitas-core-deployment MR !378 |
| K-5 | passed | `dataset-create.bpmn`: shapes in the order `ngsild-gateway` (x 296), `provision-ngsild` (396), `prune-ngsild` (556), `create-route` (716); every element has a shape or an edge; the process part did not change |
| Deviation (8) `PAUSE_SUBSCRIPTIONS` | accepted | Internal contract of one release; `SagaStepDelegate` removes `sagaError` from the payload (`INTERNAL_VARIABLE_NAMES`), so the BPMN must choose |
| Deviation (9) `PT0S` allowed | accepted, with L-2 | Useful for tests; the operator text must say that it turns D17 off |
| Deviation (10) `renovate.json` | accepted | The regex (as JavaScript) matches all 16 constants of config-adapter (also the one with `@sha256:`) and all 6 of portal-backend; the other hit of `// renovate:` in each file is the Javadoc |
| Deviation (11) test dependencies | accepted | Test scope only, versions from the parent pom; the offline build passes |

#### Findings

**L-1 · Low · A very large grace period passes the start check and makes each RECONCILE fail**
Steps: set `NGSILD_CONTEXT_RECONCILE_GRACE=PT40000000000000000S` (more than about 10^9 years) ·
Expected: the handler does not start (as for an invalid or negative value), or the value is
capped · Actual: `NgsiLdSettings.java` (`contextReconcileGrace`) accepts it; `ContextReconciler.java:282`
(`clock.instant().minus(grace)`) throws `DateTimeException: Instant exceeds minimum or maximum
instant` (checked with JDK 25). The subscription part still runs, but each RECONCILE step fails and
no folder is deleted. Only an Operator error; a value like `P100000D` works.

**L-2 · Low · The operator text of D17 does not name `PT0S` and the clock of the context backend**
`config-adapter/DEPLOYMENT.md:276` and section 8 do not say that (a) `PT0S` turns the protection of
D17 off (deviation 9), and (b) the age comes from the clock of the node (or of the storage) of
NGINX, so the clocks must be in sync; a clock of NGINX that is behind by more than the grace period
opens the K-2 window again. Also: D17 says "five intervals of Q17", but the adapter default of
`ngsild.reconcile.interval` is `PT5M` (`application.properties:291`, `DEPLOYMENT.md:266`); only the
Helm value (C7, 1 min) gives five intervals. Not a change of #2544; text only.

**L-3 · Low · Missed edge case: the folder can change between the listing and the delete of RECONCILE**
Steps: a folder of a Dataset that is not released is older than the grace period (for example after
a failed unrelease that the user moved to DRAFT, the folder is kept); the user releases the Dataset
again while a RECONCILE run is between `GET /` and the authz lookup of this folder, and
authz-repository is behind · Expected: the new folder of the release stays (D17) · Actual:
`ContextReconciler.java:283-299` decides with the `mtime` of the old listing and then deletes the
folder that `PROVISION` has just written again. The window is the time of one lookup per folder and
needs authz lag at the same time; repair as in D14 (unrelease and release). Code read; not done
live. Candidate for `/refine-spec` (for example: read the `mtime` of the folder again before the
delete).

Not a finding of #2544: subscription checks of the smoke test with the unpatched Scorpio image
(Q23); the smoke test was not run in this round.

#### Automated tests

Lua `t/run.lua` in `apache/apisix:3.17.0-debian`: 140/140. Rego `opa test policy lib providers
test data`: 501/501. config-adapter `mvn -o verify -DskipITs`: api 692, apisix 195, flowable 170,
nifi 579, ngsild 111, application 33, all passed, with spotless, PMD, CPD and SpotBugs.
`ContextStoreClientIT` 5/5 (through a temporary local Docker socket forwarder, stopped and deleted
after the run). portal-backend `mvn -o test` (portal-model `1.0.0-ctx2544-SNAPSHOT`): 1358/1358.

#### Security check

- Permissions (section 6, rows read and `@context`): passed. No change since Run 9; live:
  anonymous `@context` of the open Dataset 200, blocked endpoints 401, context ID of another folder
  404. The NetworkPolicies of the listeners are in civitas-core-deployment !378 (not checked here).
- Input: passed. The listing is read only for entries of type `directory` with a string name; names
  that are not UUIDs are not touched; an `mtime` that is not RFC 1123 gives "no time" (folder kept,
  not deleted). The grace value is checked at start (invalid, negative); very large values: L-1.
- Errors and logs: passed. The 502 title names the `@context` (K-3) and has no internal detail; the
  password is not in the config-adapter log (0 hits) and not in `ContextStore#toString`; no ERROR
  line in the adapter log of the run.
- Defaults: passed. `ngsild.context.reconcile.grace` default `PT5M`, the safe side for the release
  (D17); the default is documented in `DEPLOYMENT.md`, `application.properties` and the dev compose
  file. `PT0S`: L-2.
- Secrets and URLs: passed. `ContextStoreClientIT` uses the DEV ONLY `htpasswd` of the dev
  environment; no secret in code or in a URL.
- TR-03187 (W-1, W-3, W-12, AR-16 for this part): passed in the dev environment; AR-16 for the
  listeners depends on the NetworkPolicies of civitas-core-deployment !378 (not checked).

#### Recommendation

Ready for review: yes — no Critical and no High finding. K-1 to K-5 are closed. L-1 to L-3 are Low:
L-1 and L-2 are an Operator error and text; L-3 is a narrow race with the same repair as D14. The
security architect must still review the new component (section 7, Q9 conditions).

### civitas-core-platform#2545

| AC | Result | Evidence |
|---|---|---|
| AC-14 | code read only | developer smoke test (12.8), not repeated |
| AC-15 | passed (Rego), with finding | Rego reader-blocked test; no CREATE-only or UPDATE-only test (F-13) |
| AC-16 | passed (Rego) | `open_data_test#test_anonymous_open_ngsi_ld_writes_denied` |
| AC-17 | passed (unit) | Lua tests (AC-17) |
| AC-18 | passed (unit) | Lua tests (AC-18); PATCH and PUT only by unit test, not E2E |
| AC-19 | passed (unit) | Lua tests (AC-19) |
| AC-20 | passed, with finding | Lua `@context: foreign, inline and mixed contexts are blocked`; F-7 |

### civitas-core-platform#2546

| AC | Result | Evidence |
|---|---|---|
| AC-21 | code read only | developer smoke test (12.8), not repeated |
| AC-22 | passed (unit) | Lua path prefix rules for `/temporal`; Rego temporal = READ |
| AC-23 | code read only | 503 when the history is off (`rules.lua`); no integration test |

### civitas-core-platform#2547

| AC | Result | Evidence |
|---|---|---|
| AC-24 | passed (unit) | Lua tests (AC-24) |
| AC-25 | passed (unit) | Lua `access: own, foreign and other-dataset subscription IDs`; no E2E with a second client (F-13) |
| AC-26 | passed (unit) | Lua tests (AC-26); OPA manager path in Rego |
| AC-27 | passed (unit) | as AC-25 |
| AC-28 | passed (unit) | Lua tests (AC-28) |
| AC-29 | passed (unit) | Lua `create: target outside the allowlist or private is blocked` |
| AC-30 | **failed** | F-1, F-8 |
| AC-31 | passed (unit) | Lua tests (AC-31) |
| AC-32 | code read only | `open_data.rego:59`; no test (F-13) |

### civitas-core-platform#2548

| AC | Result | Evidence |
|---|---|---|
| AC-33 | passed (unit) | `NgsiLdSagaHandlerTest$Pause#pausesActiveSubscriptionsOfTheDatasetWithTheMarker`, `NgsiLdBpmnTest#unreleasePausesAfterRouteDeletion` |
| AC-34 | passed (unit), with finding | `$Reconcile#resumesAPlatformPausedSubscriptionOfAReleasedDatasetWithRights`; F-15 (expiry) |
| AC-35 | passed (unit) | `$Reconcile#pausesWhenTheOwnerLostTheReadPermission`, `PayloadReadRightsTest` |
| AC-36 | passed (unit) | `$Reconcile#deletesAnonymousSubscriptionsWhenOpenDataEndsOrTheyExpire` |
| AC-37 | **failed** | F-2 |
| AC-38 | partly | `$Unprovision#deletesSubscriptionsEntitiesAndHistoryOfTheDatasetOnly`, `#isIdempotent`; F-10 |

### Missed edge cases (candidates for `/refine-spec`)

- A change of a Data storage on a released Dataset (unrelease, change, release) has no prune path
  (F-2).
- The broker is down while a Dataset without NGSI-LD is updated (F-3).
- A client pauses a subscription that the platform has already paused. RECONCILE then resumes it
  against the will of the client.
- The history switch must have the same value in two places, and the context base URL must have
  the same value in two places. Nothing checks this (F-6).
- Cluster names with two labels, and wildcard DNS, in the allowlist (F-1).

### Recommendation

Ready for review: **no**.
- 1 Critical finding (F-1) and 1 High finding (F-2) are open.
- The integration and E2E checks were not repeated in this check.
- The ADR (Q9) is still open.

The phases stay `implemented`.

## 14. Delivery

_Written by `/deliver`, one sub-section for each work item._

### civitas-core-deployment#397

- MR: https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-deployment/-/merge_requests/378
  (Draft, target `develop`, labels `AI::AMBER` and `cop it-sec`), branch `feat/397-scorpio-ngsild`,
  commit `20a7ff6`. Closes civitas-core-deployment#397.
- Merge first: civitas-core-platform branch `feat/ngsild-release-images` (Q22, images `scorpio`
  and `ngsi-ld-guard`). It is not committed and not pushed yet.
- Security team: Scorpio has no authorization; two lines block the NGSI-LD paths while the plugin
  is not loaded; Operator settings that remove one line (Z-2); the edge case of Run 4 (the rule
  does not check that the route has the plugin).
- Operator notes: new component `scorpio`, off by default (component plus
  `scorpio.scorpio.enabled`). Values with defaults in `components/scorpio/README.md`
  (`history.enabled: true`, `subscriptions.reconcileInterval: PT1M`,
  `subscriptions.anonymousMaxLifetime: PT1H`, `query.maxJoinLevel: 1`). The default render
  changes only the APISIX ConfigMap, Deployment and configuration Job. Switch-off: the internal
  `@context` route stays in APISIX (Admin API commands in the README); the database stays.
  Operators set a rate limit and do not use `serverless-post-function` in an own global rule.
- Documentation impact: the Operator guide is `components/scorpio/README.md`. The public
  documentation (documentation repository) needs a page on NGSI-LD in the deployment guide.
  Proposal: one work item there when the first NGSI-LD Dataset feature (#2543) is merged.
- Follow-up work items (proposals): SASL/SCRAM for Scorpio, postponed to civitas-core-deployment#333 (Q10);
  the APISIX configuration Job deletes objects of parts that are switched off (Z-1); the rule
  also checks the plugin on the route (Run 4); NGSI-LD on in staging and UAT on a cluster (AC-2);
  Y-4 (`/refine-spec 2547`), Y-5.
- Work item #397: todos checked on 2026-10-21 except Q22 (platform branch not
  pushed) and digest pinning; Kafka SASL/SCRAM postponed to #333 (struck out); AC-1 checked, AC-2 open (not checked on a cluster).
- For the tester: the scenarios marked `#397` in section 4 are the UAT test case.
