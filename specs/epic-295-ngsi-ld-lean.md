---
id: epic-295
title: NGSI-LD API for Datasets, lean variant (Scorpio with one shared tenant)
summary: The Data Consumer reads, writes, queries the history of and subscribes to the NGSI-LD entities of one Dataset through a standard NGSI-LD API, and the Operator runs it with one database.
source: epic
epic: civitas-connect/civitas-core&295
areas: [helm, config-adapter, model-forge, portal-backend, portal-frontend, nifi-extensions, authz, apisix]
phase: designed
ai_label: AI::AMBER
created: 2026-10-14
updated: 2026-10-19
work_items:          # created in GitLab 2026-10-19, children of Epic civitas-connect/civitas-core&295
  - work_item: civitas-core-deployment#397
    title: Scorpio NGSI-LD broker in the Helmfile, off by default
    depends_on: []
    phase: planned
  - work_item: civitas-core-platform#2542
    title: NGSI-LD @context and validation schemas for each Data structure version
    depends_on: []
    phase: designed   # 2026-10-19: @context through the named API, IRI namespace, deny route (11.10, D1, D2, D7)
  - work_item: civitas-core-platform#2543
    title: NGSI-LD Data storage and Pipeline sink
    depends_on: ["civitas-core-deployment#397", "civitas-core-platform#2542"]
    phase: designed   # 2026-10-19: several nodes of one type allowed, same version (11.10, D5, D6); R-30 dropped; AC-49 text to correct (Q21); AC-46 (E10) implemented 2026-10-15, see 12.15
  - work_item: civitas-core-platform#2544
    title: Named NGSI-LD API, read access
    depends_on: ["civitas-core-platform#2543"]
    phase: implemented
  - work_item: civitas-core-platform#2545
    title: Write access through the NGSI-LD API
    depends_on: ["civitas-core-platform#2544"]
    phase: designed   # 2026-10-19: PUT /entities/{id} needs only UPDATE (Decision log); OPA mapping open
  - work_item: civitas-core-platform#2546
    title: Entity history and NGSI-LD Temporal API
    depends_on: ["civitas-core-platform#2544"]
    phase: implemented
  - work_item: civitas-core-platform#2547
    title: NGSI-LD subscriptions
    depends_on: ["civitas-core-platform#2544"]
    phase: implemented
  - work_item: civitas-core-platform#2548
    title: NGSI-LD in the Dataset lifecycle
    depends_on: ["civitas-core-platform#2545", "civitas-core-platform#2546", "civitas-core-platform#2547"]
    phase: implemented
  - work_item: civitas-core-platform#2549
    title: Time of observation (observedAt) for Pipeline writes
    depends_on: ["civitas-core-platform#2543", "civitas-core-platform#2546"]
    phase: designed      # added 2026-10-16 by /refine-spec, path B; designed 2026-10-19 (11.10, D3, D4); own MR after !976
  - work_item: civitas-core-platform#2550
    title: Remove a Data storage node with a choice to delete its data (all Data storage types)
    depends_on: ["civitas-core-platform#2543"]
    phase: planned       # added 2026-10-19 (D-i decision); own MR
  - work_item: civitas-core-platform#2551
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
- One or more NGSI-LD Data storages for each Dataset, one for each entity
  type. Each type is a Data structure version and occurs only once in the
  Dataset. All write into the data of the Dataset; one named API shows all
  types (AC-49). Pipeline sink,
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

The work items are children of Epic civitas-connect/civitas-core&295 (created 2026-10-19). Merge order:

| Work item | Delivers | Depends on | After the merge |
|---|---|---|---|
| civitas-core-deployment#397 | Scorpio in the Helmfile: all-in-one with Kafka, external database, default tenant, history switch, egress NetworkPolicy. Off by default | — | Nothing changes for users. An Operator can switch NGSI-LD on |
| civitas-core-platform#2542 | Public `@context` for each available Data structure version; NGSI-LD attribute types; validation schemas for each payload form | — | Clients can load the `@context` of a Data structure version |
| civitas-core-platform#2543 | NGSI-LD Data storages in the portal and config adapter: one for each entity type of a Dataset (AC-49); Pipeline sink that writes entities with the Dataset in the ID and validates them | civitas-core-deployment#397, #2542 | A Data Architect fills an NGSI-LD Data storage from a Pipeline. No API yet |
| civitas-core-platform#2544 | Named API standard `NGSI_LD`; APISIX route with the NGSI-LD guard plugin (read rules); OPA mapping of NGSI-LD paths | #2543 | Data Consumers read and query the entities of a released Dataset |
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

  # AC-12 · #2544
  Scenario: Blocked endpoints
    When a logged-in client calls /csourceRegistrations, /entityMap or /jsonldContexts on the API of P
    Then the response is 403
    And for an anonymous client the response is 401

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

  # AC-49 · #2543 (added 2026-10-19, changed 2026-10-19, see Decision log)
  Scenario: Several NGSI-LD Data storages of a Dataset with different entity types
    Given Dataset P has an NGSI-LD Data storage "ParkingSpot 1.0" and an NGSI-LD Data storage "EVChargingStation 1.0"
    And the Pipeline "Parkplätze" writes ParkingSpot and the Pipeline "Ladesäulen" writes EVChargingStation
    When a client reads the entities through the named API of P
    Then it gets the entities of both types
    And a third NGSI-LD Data storage "ParkingSpot 1.0" in P is rejected, also when two saves run at the same time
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
  `FlowPath.derive`). A Dataset with several entity types needs one Data
  storage node for each type (AC-49).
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
| read `@context` of an available Data structure version (AC-3, Q20) | Dataset | Dataset | Group with `DATASET_PAYLOAD_READ`; anonymous when open data | everybody else |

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
  bodies are not written into logs or saga errors.

## 8. Operator impact

- New Helm values (secure default in brackets): NGSI-LD on/off (off), history
  on/off (off), database connection of the broker (none; required when
  NGSI-LD is on), maximum lifetime of anonymous subscriptions (1 hour),
  maximum `joinLevel` (1), maximum number of anonymous subscriptions for each
  Dataset (100), Kafka topics with an installation prefix.
- One value, several consumers: the history switch goes to the broker and to
  the config adapter; the public API base URL goes to portal-backend (context
  IRIs) and to the config adapter (context base of the plugin). The Helm chart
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
- [ ] Q9 Architecture board and security architect: exception from ADR 023, 032, 044 for the guard plugin (11.0, draft ADR). Blocks #2544. — Architecture board
- [ ] Q10 Does Scorpio connect to Kafka with SASL/SCRAM (ADR 043)? — PoC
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
- [ ] Q21 AC-49 and decision E10 still say "each entity type once in the
  Dataset", which D5 replaced (several Data storage nodes of one type, same
  version, D6). AC-12 still blocks all of `/jsonldContexts`, which D1 opens for
  `GET /jsonldContexts/{urn}`. Correct AC-49, AC-12 and E10 with `/refine-spec`. — Developer
- [ ] Q14 Scorpio loads the `@context` documents directly from portal-backend.
  Must a separate backend serve them on the data path, or must Scorpio load
  them through APISIX like every other client? — Architecture board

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
| 2026-10-14 | Subscriptions: owner in the ID, managers through the standard API; the plugin asks OPA a second time for the path `subscription-management` | Complete standard API, no change of OPA | Developer |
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
| 2026-10-14 | ADR needed: exception from ADR 023, 032, 044 for the guard plugin (option a); OPA stays the decision point for Permissions; plugin denials logged in OPA decision log format | The plugin decides the Dataset boundary and reads bodies; the ADRs exclude that at the gateway | Developer, to the architecture board |
| 2026-10-14 | Loss of read Permission, end of open data, expiry, unrelease: periodic RECONCILE (Flowable timer → adapter `ngsild`), owner rights from `authz-repository`; interval Helm value, default 5 min | No events exist for Assignment or membership changes; one mechanism covers all cases; fits ADR 031 | Developer |
| 2026-10-14 | Guard plugin installed with the custom plugin mechanism of the APISIX chart (ConfigMap), no own APISIX image | Smallest change to the deployment | Developer |
| 2026-10-14 | Validation schemas (JSON Schema 2020-12) generated by the config adapter from the inlined Data structure version and the NGSI-LD attribute types, shipped in the route configuration | Model Forge emits no events (ADR 052); the saga already carries the inlined Data structure | Developer |
| 2026-10-14 | Scorpio uses the platform Kafka with SASL/SCRAM and an installation prefix for topics | ADR 026, 043 | Developer |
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
| 2026-10-15 | E10: several Pipelines may write into one NGSI-LD Data storage (option A). The rule "a Data storage belongs to one Pipeline" does not apply to NGSI_LD; the other Data storages keep it. Rejected: B, several NGSI-LD Data storages with the same entity type in one Dataset (configuration twice, allowlist and `@context` link can differ); C, one Pipeline with several Data sources (rebuild of the flow planner for all Data storages) | Master data and measurements of one thing come from different Data sources (SQL, MQTT) and belong into one entity, e.g. a `WeatherObserved` with its `location` (required by the Smart Data Model) and its measurements. NGSI-LD merges the attributes of an entity anyway (upsert with `options=update`). Found while the demo collection `weather-ngsi-ld` was built | Developer, to the Product Owner (decided: AC-46 stays) |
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

---
<!-- The sections below are written by later phases. Leave the headings. -->

## 11. Design

> **#2549, the `@context` access (Q20, R-50) and Data storage nodes of one type:** designed
> 2026-10-19 in 11.10. Where 11.10 and 11.1 to 11.9 disagree, 11.10 applies.

Input: the concept interview of 2026-10-14, code of
`feat/ngsi-ld` and `develop` (2026-10-14), valid ADRs. Precondition: the
spec is still `draft`; the developer decided to design locally before the
Product Owner approves it (Decision log). The design depends on an
architecture decision: see 11.0.

### 11.0 Architecture decision needed first

The guard plugin enforces the boundary between Datasets in the API gateway
and reads and rewrites bodies. This is in conflict with three Accepted ADRs:

- ADR 023: Rego is the single source of truth for authorization rules; a
  custom APISIX plugin is a rejected alternative.
- ADR 032: authorization logic stays in OPA; denials outside OPA must be
  logged in the format of the OPA decision log.
- ADR 044: rejects body parsing and custom plugin work at the gateway for
  authorization rules.

The design follows option (a) of the interview: an ADR (or the missing
document of ADR 046) makes a narrow exception — a third-party backend that
cannot enforce the rules itself gets a gateway plugin that enforces only the
boundary between Datasets and the form of requests; OPA stays the decision
point for Permissions. Proposed content of the exception (ADR draft, not filed):

- Scorpio runs with its default tenant and one database from the Operator.
  One tenant (database) per Dataset is not manageable for Operators that
  provide databases by hand.
- The APISIX plugin `ngsi-ld-guard` (Lua) runs on every NGSI-LD route after
  `openid-connect` and `opa`. It enforces only the Dataset prefix in paths,
  queries, bodies and responses; the form of requests (known compact keys,
  own `@context`, validation against the Data structure, size limits); and
  the rules of subscriptions (ID with owner, allowlist of targets, maximum
  lifetime).
- OPA stays the decision point for every Permission. Where the plugin needs a
  Permission decision (subscription manager), it asks OPA.
- The plugin logs every denial in the format of the OPA decision log (ADR 032)
  and as JSON (ADR 034).
- The plugin configuration comes only from the config adapter (saga) through
  the route.
- The exception applies only to NGSI-LD routes.
- Rejected alternatives: one tenant per Dataset (see above); an own backend
  service before Scorpio (variant "full": more state, attack surface and
  code); the body to OPA with rules in Rego (APISIX 3.18 does not send the
  body to OPA, ADR 044 rejects body forwarding); a scope or field instead of
  the ID prefix (Scorpio does not filter by them on operations by ID).
- Consequences: custom security code in Lua in the gateway; every Dataset
  boundary depends on the plugin; isolation is logical, not physical.
  Required: allowed and blocked tests for every rule, NetworkPolicy so that
  only APISIX, NiFi and the config adapter reach Scorpio, review by the
  security architect.

The architecture board and the security architect decide. **#2544 and later
must not be merged before that decision.**

### 11.1 Affected components

| Area | Component | Change |
|---|---|---|
| helm | new component `scorpio` (civitas-core-deployment) | New Helm chart and hardened image: Scorpio all-in-one with Kafka, at least 2 replicas, default tenant only, external database from the Operator, Kafka with SASL/SCRAM and installation prefix for topics, history switch, NetworkPolicy (ingress only from APISIX, NiFi, config adapter; egress to the database, Kafka and the internet for notifications, no private or cluster ranges) |
| helm | `apisix` | Install the guard plugin with the chart's custom plugin mechanism (ConfigMap, Lua path), add it to the plugin list |
| helm | `config-adapters` | New values: broker URL, history switch, reconcile interval, maximum lifetime of anonymous subscriptions, maximum `joinLevel` |
| apisix | **new** plugin `ngsi-ld-guard` (Lua, new folder in civitas-core-platform) | Enforces the rules of 11.4 on every request of an NGSI-LD route; answers `/types` and `/attributes`; filters responses; logs denials (ADR 032, ADR 034) |
| config-adapter | `config-adapter-apisix` | Upstream of an NGSI-LD route is Scorpio, not the gateway. Adds the guard plugin with its configuration (11.2 C3) to the route body; keeps it on update and restore. Removes any client header `NGSILD-Tenant`. Reuse from `feat/ngsi-ld`: `RouteUpstreamKind`, `RouteUpstreams`, `PathRewrite`, route label |
| config-adapter | `config-adapter-ngsild` | New lean handler: PROVISION, PAUSE, UNPROVISION, RECONCILE (11.2 C5). No tenant database, no history tables, no gateway configuration. Reuse: `ScorpioClient`, `NgsiLdSinks`, saga skeleton |
| config-adapter | `config-adapter-api` | Entity ID rule with the Dataset (11.2 C1); generator of validation schemas from a Data structure version (11.2 C4). Reuse: `NgsiLdSchema`, `ApiStandard.NGSI_LD` |
| config-adapter | `config-adapter-nifi` | NGSI-LD sink stage passes the Dataset ID to the processor instead of a tenant |
| config-adapter | `config-adapter-flowable` | Steps in create, update, unrelease and delete workflows (from `feat/ngsi-ld`); **new** timer workflow for RECONCILE |
| nifi-extensions | `nifi-ngsild-processors` | `PutNgsiLdEntity`: new property Dataset ID, ID rule with the Dataset, no tenant header. History processor not taken |
| portal-model | enums | `DataSinkType.NGSI_LD`, `ApiStandard.NGSI_LD`, `PermissionName.DATASET_SUBSCRIPTION_MANAGE`, `RoleDefault` (Data Steward, Data Owner). Not taken: `NGSI_LD_HISTORY`, `NGSI_TEMPORAL_SUBSCRIPTION` |
| portal-backend | sinks, named APIs, contexts | NGSI-LD sink configuration with allowlist; named API standard; public `@context` endpoint; context links. Reuse from `feat/ngsi-ld` without history parts |
| model-forge | runtime schemas | NGSI-LD sink in `datasink.schema.json`; no connector |
| authz | OPA data and provider | NGSI-LD path mapping from `feat/ngsi-ld`, including `temporal` (READ) and `subscription-management` (manager). No new logic |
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
| C3 | Guard plugin configuration (on each NGSI-LD route) | Dataset ID; for each entity type: allowed attributes with NGSI-LD type, `@context` URL, validation schemas; allowlist of notification targets; maximum lifetime of anonymous subscriptions; maximum `joinLevel`; history on or off; internal broker URL; OPA URL and the manager path for the second decision | config adapter (writes), plugin (reads) |
| C4 | Validation schemas | JSON Schema 2020-12 (ADR 045, 048), one per entity type and payload form (normalized, concise, keyValues for writes where the standard allows it; partial forms for PATCH). Generated by the config adapter from the inlined Data structure version and the NGSI-LD attribute types | plugin, NiFi processor |
| C5 | Saga commands, adapter `ngsild` (when the handler is not registered, the orchestrator skips the NGSI-LD steps of unrelease and delete with a warning, AC-45; added 2026-10-15) | PROVISION (check broker reachable, nothing to create); PRUNE (create saga after PROVISION, only with an NGSI-LD Data storage: delete entities and history of types that are no longer in the Data storages — changed 2026-10-15, was in the update saga); PAUSE (deactivate all subscriptions of the Dataset); UNPROVISION (delete entities, history and subscriptions of the Dataset, in pages, idempotent); RECONCILE (11.3 flow 4) | Flowable orchestrator |
| C6 | NiFi processor `PutNgsiLdEntity` | Property Dataset ID (required) replaces the tenant property; failure relationship with the cause for invalid entities | config adapter NiFi stage |
| C7 | Helm values | `ngsild.enabled` (false), `ngsild.history.enabled` (true), `ngsild.database.*` (required when enabled), `ngsild.subscriptions.anonymousMaxLifetime` (1h), `ngsild.subscriptions.reconcileInterval` (1m, interim until Q17), `ngsild.query.maxJoinLevel` (1), Kafka SCRAM user and topic prefix | Operator |
| C8 | Public API path | `https://api.<domain>/v1/datasets/{datasetId}/{slug}/ngsi-ld/v1/…` (ADR 039, 040) | Clients |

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
| `GET/PATCH/DELETE /subscriptions/{id}` | Dataset in the ID = route; owner = `sub`, or manager (second OPA decision on the path `subscription-management`) |
| `GET /subscriptions` | Read from Scorpio, keep the IDs of the Dataset (and of the owner unless manager), paginate in the plugin |
| Blocked | `/csourceRegistrations`, `/entityMap`, `/jsonldContexts`, `/csourceSubscriptions` → 403 (also mapped in OPA). Exception since 2026-10-19: `GET /jsonldContexts/{urn}` for the URNs of the Dataset (11.10, D1) |

### 11.5 Flow

```mermaid
flowchart LR
    C[Client] --> AX["APISIX route per API<br/>openid-connect, opa"]
    AX -->|"Permission (path + method)"| OPA[OPA]
    AX --> G["ngsi-ld-guard<br/>rules 11.4"]
    G -->|"manager?"| OPA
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
    participant S as Scorpio
    C->>A: POST /entityOperations/upsert [P:1, P:2, W:9]
    A->>A: token valid, OPA: CREATE and UPDATE on Dataset P
    A->>G: request
    G->>G: W:9 has a foreign prefix → error entry
    G->>G: P:2 not valid against the schema → error entry
    G->>S: upsert [P:1]
    S-->>G: result
    G-->>C: 207 with results for P:1, P:2, W:9
```

Subscription with owner (flow 2): the plugin sets the ID with Dataset and
`sub`, checks the target and the expiry, then forwards the request.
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
| ADR 023, 032, 044 authorization | **Deviation**, see 11.0. Mitigation: OPA stays the decision point for every Permission; the plugin decides only the Dataset boundary and the request form; its denials are logged in the format of the OPA decision log |
| ADR 031 orchestrated saga | Adapters only execute commands; the timer workflow is in the orchestrator ✅ |
| ADR 038 platform scope | NGSI-LD broker is in scope; the database may come from the Operator ✅ |
| ADR 039, 040 Dataset API | Path and standard enum `NGSI_LD` ✅ |
| ADR 043 Kafka SASL/SCRAM | Scorpio uses the platform Kafka with SCRAM 🔍 PoC: Scorpio Kafka client settings |
| ADR 024 Linkerd | Scorpio in the mesh; notifications leave the mesh to the internet through the egress policy |
| ADR 034 logging | Plugin logs JSON, with Dataset and user ID, never payloads |
| ADR 045, 048 JSON Schema 2020-12 | Validation schemas ✅ |
| ADR 047 NiFi, ADR 052 Model Forge | Pipelines write; schemas are pulled through the saga ✅ |
| ADR 012 deployment | Helm chart in the Helmfile ✅ |
| Principle 7 standard before custom | Tension: the plugin is custom security code → part of the ADR |
| Principle 9 consistency | Tension: Lua is new → part of the ADR; plugin kept small |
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
| Plugin → OPA second decision | Plugin only | — | Same token as the request; internal network |
| Adapter → authz-repository, Scorpio | Adapter only | — | Internal network, service accounts |
| Large bodies and batches | Internet | Memory exhaustion in APISIX | Body size limit, batch size limit (W-13) |
| Plugin denials | — | Missing audit | Log every denial with reason (L-2, ADR 032) |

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
| AC-7 to AC-13, AC-39 to AC-42 | Unit (Lua: prefix, `idPattern`, filters), integration (APISIX + Scorpio in dev environment), E2E | Every boundary rule with an allowed and a blocked test; OPA mapping with Rego tests |
| AC-14 to AC-20 | Unit (Lua, schema generator in Java), integration, E2E | Allowed and blocked for each Payload Permission |
| AC-21 to AC-23 | Integration, E2E | History on and off |
| AC-24 to AC-32 | Unit (Lua: ID, allowlist, private ranges), integration, E2E | Manager allowed and blocked; anonymous allowed and blocked |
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
| 4 | #2544 | Plugin (read rules), route with C3, OPA mapping, named API standard, frontend API page | Plugin skeleton, C3 | Read API works. **Needs the ADR decision** |
| 5 | #2545 | Plugin write rules and validation | — | Write API works |
| 6 | #2546 | Temporal paths in plugin and OPA, history switch in C3 | — | Temporal API works when history is on |
| 7 | #2547 | Subscription rules (C2), allowlist in portal, Permission and Role defaults | C2 | Subscriptions work; lifecycle not yet complete: an unreleased Dataset keeps sending notifications until #2548 |
| 8 | #2548 | PAUSE, UNPROVISION, RECONCILE, timer workflow | — | All lifecycle ACs |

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
| portal-backend | `NgsiLdContextController`, `security.permit-paths` | The endpoint `/v1/contexts/{urn}` stays, without authentication, **for cluster-internal callers only** (Scorpio, NiFi, guard plugin). The response is no longer `Cache-Control: public` |
| portal-backend | `DataSinkService` | `validateUniqueNgsiLdEntityType` is removed (D5). New check: all NGSI-LD Data storages of one Dataset with the same entity type use the same Data structure version (D6); otherwise 409 with a clear message |
| portal-frontend | NGSI-LD panel, named API page | Shows the error of D6. Shows the context links of the named API (new path) |
| apisix | `ngsi-ld-guard` | Answers `GET …/jsonldContexts/{urn}` itself (D1). Accepts and rewrites context URLs only in `@context` members and `Link` header values, never in other strings (also fixes R-7) |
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
| C3 | Guard plugin configuration | The context URL of each entity type is given in the internal form. The plugin accepts a context URL from a client when it is the internal form or the public form of a URN of the Dataset below **any** named NGSI-LD API of the same Dataset (pattern: `<api base>/v1/datasets/<own Dataset>/<any slug>/ngsi-ld/v1/jsonldContexts/<URN of an own type>`). In responses it writes the public form of its own route |
| C6 | NiFi `PutNgsiLdEntity`, property `Observed At Field` | Meaning changed: the field stays an attribute; its value must be a date-time (shared format rules, `t/format-cases.json`); `observedAt` = the value in UTC. Unset: no `observedAt` |
| C8 | Public API path | New: `GET https://api.<domain>/v1/datasets/{datasetId}/{slug}/ngsi-ld/v1/jsonldContexts/{urn}` ("Serve @context", GS CIM 009) for the URNs of the Data structure versions of the Dataset. Other URNs: 404. Response `application/ld+json`, `Cache-Control: private` |
| C9 | Term IRIs (new, written down) | `<logical Data structure URN>#<term>`; `@vocab` the same. Stable across versions and API domains. The same Data structure in two Datasets gives the same IRIs |
| C10 | Internal context endpoint (new, written down) | `http://<portal-backend service>/v1/contexts/{urn}`, without authentication, only AVAILABLE versions (AC-4). Never reachable through APISIX (deny route, test) |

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
    C->>A: GET …/ngsi-ld/v1/jsonldContexts/{urn}
    A->>A: OPA: READ on the Dataset (anonymous only for open data)
    A->>G: request
    G->>G: URN is a type of this Dataset? else 404
    G->>B: GET /v1/contexts/{urn} (cluster-internal)
    B-->>G: @context (AVAILABLE only)
    G-->>C: 200 application/ld+json, private
    Note over C,S: Writes and queries: the client sends the public URL;<br/>the plugin rewrites only @context and Link to the internal URL;<br/>Scorpio loads it from portal-backend directly.
    C->>A: GET /v1/contexts/{urn} (old public path)
    A-->>C: 404 (deny route)
```

#### Architecture check

| ADR / principle | How the addendum follows it |
|---|---|
| ADR 023, 032, 044 | OPA decides READ for the context path; the plugin decides only that the URN belongs to the Dataset (boundary, as in 11.0). No new authorization logic outside OPA |
| ADR 039, 040 Dataset API | The context is part of the named API path ✅ |
| ADR 014 API management | Public access only through APISIX; the internal endpoint is blocked at the gateway ✅ |
| Principle 7 standard before custom | Standard endpoint `jsonldContexts/{id}` instead of an own path ✅ |
| Q14 (open, Architecture board) | Scorpio still loads the context directly from portal-backend. If the board decides "through APISIX", only the internal URL changes |

#### Threat check

| Entry point or flow | Who reaches it | Attacker gains | Control |
|---|---|---|---|
| `GET …/jsonldContexts/{urn}` | Internet; anonymous for open data | The model of a Dataset without read access | OIDC, OPA READ on the Dataset; plugin: URN must be a type of the Dataset, else 404 (W-1, W-3) |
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

## 12. Implementation notes

Branch `feat/ngsi-ld-lean`. All eight work items were built together in one branch, in parallel
work packages against the design in section 11. The sub-sections below map the
work to the work items. Integration test: `dev-environment/ngsi-ld/smoke-test.sh` (two Datasets,
see 12.9).

### civitas-core-deployment#397

- Not changed in the deployment repository (Decision log). What it needs (values as of
  2026-10-15; history default and reconcile interval changed 2026-10-19, see C7):

| Part | Content | Secure default |
|---|---|---|
| Component `scorpio` | Helm chart (own chart in the Helmfile, ADR 012), image built from Scorpio 6.0.1 source like `dev-environment/ngsi-ld/scorpio/Dockerfile`, hardened per container-image guidelines (non-root, read-only root FS, pinned digest) | `ngsild.enabled: false` |
| Replicas | ≥ 2 replicas, PDB, rolling update `maxUnavailable: 0` | – |
| Database | PostgreSQL + PostGIS, from the platform deployment or external from the Operator: host, port, database, user, password from a Secret. No `CREATEDB` right. Scorpio runs only the default tenant | required when enabled |
| Kafka | platform Kafka with SASL/SCRAM (ADR 043): own KafkaUser for Scorpio, topics `civitas.scorpio.*` (ENTITY, REGISTRY, TEMPORAL, SUB_ALIVE, SUB_SYNC, HIST_SUB_SYNC). Open: Scorpio's Kafka client settings for SCRAM (spec Q10) | – |
| History | `SCORPIO_HISTORY_AUTORECORDING` from `ngsild.history.enabled`; the same value to the config adapter (`APISIX_NGSILD_HISTORY_ENABLED`) | `false` |
| NetworkPolicy | ingress to Scorpio only from APISIX, NiFi, config adapter; egress to the database, Kafka, DNS, and the internet on 443/80 without private, link-local and cluster ranges (notifications) | default deny |
| APISIX | install `apisix-plugins/ngsi-ld-guard` with the chart's custom-plugin mechanism (ConfigMap mounted below a Lua path, `apisix.customPlugins` / `extra_lua_path`), add `ngsi-ld-guard` to the enabled plugin list; route for public `@context` documents (`/v1/contexts/*`, GET/HEAD, no auth) like `dev-environment/apisix/seed-routes.sh` step 5 | – |
| Config adapter | env: Scorpio URL, broker URL for APISIX upstream, public/internal context base, history flag, anonymous max lifetime (`PT1H`), max joinLevel (`1`), reconcile interval (`PT5M`), authz-repository user-context URL, OPA URL/policy | NGSI-LD off when the Scorpio URL is empty |
| NiFi | `nifi-ngsild-nar` in the NiFi image; broker URL and internal context base for the config adapter's NiFi stage | – |
| Linkerd | Scorpio meshed; egress to external notification targets outside the mesh | – |
| Kyverno | the Scorpio chart must pass the enforced policies | – |
| APISIX shared dict | `nginx_config.http.custom_lua_shared_dict.ngsi-ld-guard-locks: 1m` (lock for anonymous subscriptions; without it the plugin rejects them) | required |
| Rate limiting | an APISIX global rule (e.g. `limit-count`/`limit-req`) for NGSI-LD routes, at least for anonymous clients (spec G-8) | Operator decides the values |
| One value, several consumers | history switch → Scorpio `SCORPIO_HISTORY_AUTORECORDING`, config adapter `APISIX_NGSILD_HISTORY_ENABLED` and `NGSILD_HISTORY_ENABLED`; public API base URL → portal-backend `civitas.api.base-url` and config adapter `APISIX_NGSILD_CONTEXT_PUBLIC_BASE` | from one Helm value each |
| DNS check | `APISIX_NGSILD_RESOLVE_TARGETS` stays `true`; the APISIX pod must resolve public names | `true` |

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

### civitas-core-platform#2544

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

### civitas-core-platform#2545

- Plugin: prefix on every ID, own `@context` only, compact keys only, type and value validation,
  batch results (207; all invalid → 207 without a broker call; empty batch → 400; `upsert` with
  `options=update` skips the required check).
- Numbers re-encoded by the plugin keep 16 significant digits (cjson limit).

### civitas-core-platform#2546

- Plugin: `/temporal/**` GET only, prefix rules, 503 when the history is off.
- Scorpio `SCORPIO_HISTORY_AUTORECORDING` and config adapter `APISIX_NGSILD_HISTORY_ENABLED` must
  have the same value.

### civitas-core-platform#2547

- Plugin: subscription ID with Dataset and owner, owner check, manager check as a second OPA
  decision, allowlist and private-range check, anonymous expiry cap, filtered list with own
  pagination, marker `X-Civitas-Paused-By-Platform` (receiverInfo) removed from responses and rejected in requests.
- portal-model: `DATASET_SUBSCRIPTION_MANAGE`, Roles Data Steward and Data Owner.
- portal-backend and frontend: allowlist validation rejects internal hosts (localhost,
  `*.localhost`, `*.svc`, `*.cluster.local`, single-label names, private and reserved IP ranges in
  all notations). AC-30 was reworded accordingly.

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
  Proved by probe. #2545, #2547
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
- [ ] R-20 · Low · `rules.lua:2601`: the 403 detail contains the raw DNS resolver error with the
  cluster DNS address. #2547
- [ ] R-21 · Low · `ngsi-ld-guard.lua:192-194`, `:759`: denial log writes `sub` and the full URI
  without a mask (section 7). #2544
- [ ] R-22 · Low · `rules.lua:872`: sub-attributes of a normalized attribute are not validated
  (write-path parity, AC-6). Proved by probe. #2545
- [ ] R-23 · Low · No CI job runs `apisix-plugins/ngsi-ld-guard/t/run.lua`;
  `ngsi-ld-guard.lua` (I/O, lock, response filter, rewrites) has no automated test. #2544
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
- [ ] R-29 · Low · `NgsiLdConfiguration.java:32`, `datasink.schema.json:175`: allowlist text says
  `*` matches characters in the host; E5 allows whole labels only. #2547
- [x] R-30 · Low · `DataSinkService.validateUniqueNgsiLdEntityType`: uniqueness only in the
  application, no database constraint; two saves at the same time can both pass (AC-49). #2543
  → Dropped 2026-10-19: several nodes of one type are allowed (D5); the check is removed, D6 replaces it.
- [ ] R-31 · Low · `DATASET_SUBSCRIPTION_MANAGE` uses operation MANAGE, which the authorization
  data model does not list (change in agent-context); `dev-environment/authz/seed-authz-role-permissions.sql`
  does not seed it. #2547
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
- [ ] R-43 · D-g (AC-55, AC-56): flag "Enable subscriptions" on the named NGSI-LD API (portal
  model, form, release preview), into the route; plugin rejects `/subscriptions` when off;
  PAUSE or delete of existing subscriptions when switched off (saga, not only RECONCILE). #2547,
  #2548
- [ ] R-44 · Q17 interim: default `reconcileInterval` 1 min (Helm, `application.properties`,
  timer BPMN, `DEPLOYMENT.md`). With 1 min, R-13 gets worse (about 525,000 process instances a
  year): Flowable history cleanup is needed. Events instead of the timer stay a follow-up; until
  then R-6 and R-18 stay relevant. #2548
- [ ] R-45 · N4 (AC-57): wait step in the unrelease saga (request timeout of the route, Pipelines
  stopped) and a test. #2548
- [ ] R-46 · Q18 (AC-44): remove the limit of anonymous subscriptions for each Dataset from the
  plugin (`max_anonymous_subscriptions`, count scan, Dataset lock), Helm and the tests. Keep the
  1 h lifetime. This also removes R-19 and the scan part of R-14. #2547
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

Not checked: phase `planned`, deployment repository not changed. AC-2 not checked.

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
