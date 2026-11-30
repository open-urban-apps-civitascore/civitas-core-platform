---
id: epic-295
title: NGSI-LD API for Datasets, lean variant (Scorpio, one tenant per Dataset)
summary: The Data Consumer reads, writes, queries the history of and subscribes to the NGSI-LD entities of one Dataset through a standard NGSI-LD API. Each Dataset is one tenant of the broker, and the Operator runs all tenants in one database.
source: epic
epic: civitas-connect/civitas-core&295
areas: [helm, config-adapter, model-forge, portal-backend, portal-frontend, nifi-extensions, authz, apisix]
phase: implemented   # branch feat/ngsi-ld-schema-per-tenant; not verified in this design yet
ai_label: AI::AMBER
created: 2026-10-14
updated: 2026-10-30
work_items:          # children of the child Epics 300 to 305 of Epic civitas-connect/civitas-core&295
  - work_item: civitas-core-deployment#397
    parent: civitas-core&301
    title: Scorpio NGSI-LD broker in the Helmfile, off by default
    depends_on: []
    phase: designed      # needs the Scorpio image with the patches, SCORPIO_TENANT_ISOLATION=schema, the database owner role (12)
  - work_item: civitas-core-platform#2542
    parent: civitas-core&302
    title: NGSI-LD @context and validation schemas for each Data structure version
    depends_on: []
    phase: implemented
  - work_item: civitas-core-platform#2543
    parent: civitas-core&301
    title: NGSI-LD Data storage and Pipeline sink
    depends_on: ["civitas-core-deployment#397", "civitas-core-platform#2542"]
    phase: implemented
  - work_item: civitas-core-platform#2544
    parent: civitas-core&302
    title: Named NGSI-LD API, read access
    depends_on: ["civitas-core-platform#2543"]
    phase: implemented
  - work_item: civitas-core-platform#2545
    parent: civitas-core&300
    title: Write access through the NGSI-LD API
    depends_on: ["civitas-core-platform#2544"]
    phase: implemented
  - work_item: civitas-core-platform#2546
    parent: civitas-core&304
    title: Entity history and NGSI-LD Temporal API
    depends_on: ["civitas-core-platform#2544"]
    phase: implemented
  - work_item: civitas-core-platform#2547
    parent: civitas-core&305
    title: NGSI-LD subscriptions
    depends_on: ["civitas-core-platform#2544"]
    phase: implemented
  - work_item: civitas-core-platform#2548
    parent: civitas-core&305
    title: NGSI-LD in the Dataset lifecycle
    depends_on: ["civitas-core-platform#2545", "civitas-core-platform#2546", "civitas-core-platform#2547"]
    phase: implemented
  - work_item: civitas-core-platform#2549
    parent: civitas-core&301
    title: Time of observation (observedAt) for Pipeline writes
    depends_on: ["civitas-core-platform#2543", "civitas-core-platform#2546"]
    phase: designed      # design in 11.10; own MR after this feature
  - work_item: civitas-core-platform#2550
    parent: civitas-core&303
    title: Remove a Data storage node with a choice to delete its data (all Data storage types)
    depends_on: ["civitas-core-platform#2543"]
    phase: planned       # own MR
  - work_item: civitas-core-platform#2551
    parent: civitas-core&303
    title: Several Pipelines write into one PostGIS table
    depends_on: ["civitas-core-platform#2543"]
    phase: planned       # own MR, after this feature
---

<!-- Written from the concept interview of 2026-10-14 (decisions in the
     Decision log). Product Owner points decided 2026-10-19. Alternative to the
     "full" variant on branch feat/ngsi-ld. -->

# epic-295 · NGSI-LD API for Datasets, lean variant

## 1. Problem and goal

Municipalities use external components that speak NGSI-LD: dashboards, digital
twins, smart-city applications, and brokers of v1 installations. Today a
Dataset offers only STA (FROST) and OWS (GeoServer), so these components cannot
use the data of the platform. After the feature, a Dataset can store NGSI-LD
entities and publish them through a standard NGSI-LD API (ETSI GS CIM 009
V1.9.1): read, write, temporal queries and subscriptions. Each Dataset is one
tenant of the broker. All tenants are schemas in one database, because
operators provide databases partly by hand on external servers and cannot
manage one database for each Dataset. User journeys: Epic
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

- NGSI-LD broker Scorpio, built by the platform with its patches. Each Dataset
  is one NGSI-LD tenant of the broker: one PostgreSQL schema in the one
  database of the broker (D18).
- The gateway sets the tenant from the route. A client cannot select another
  tenant. Entities, history and subscriptions of other Datasets are invisible
  and cannot be changed.
- One or more NGSI-LD Data storages for each Dataset, one or more for each
  entity type. Each type is a Data structure version; all Data storages of one
  type in the Dataset use the same version. All write into the tenant of the
  Dataset; one named API shows all types (AC-49). Pipeline sink, `@context` for
  each Data structure version. The sink also accepts ready NGSI-LD entities
  from the source, under the closed world (AC-58, Q19).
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
  notification targets for each named API.
- Release, unrelease, change and delete of a Dataset with NGSI-LD.

### Out of scope

- A pull connector for an external NGSI-LD broker. External systems push
  through the write API — Epic civitas-core&300 (optional by the Epic).
- Context Source Registrations and federation.
- Queries across Datasets, Data pools or the Tenant. Linked entities of other
  Datasets are not embedded.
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
  platform deletes subscriptions on events instead (Decision log).
- Synchronization between Data storages when a client writes directly.
- A switch "Require authentication for data writes" (Epic 300). Writes always
  need a login; there are no anonymous writes (Decision log).
- A generic write gateway for all APIs.
- Deleting the empty schema of a deleted Dataset. Scorpio has no API to delete a
  tenant; the Operator can drop it (section 8).

### Work items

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
| civitas-core-deployment#397 | Scorpio in the Helmfile: the platform image with its patches, all-in-one with Kafka, one database (one schema for each tenant), history switch, context backend, egress NetworkPolicy. Off by default | — | Nothing changes for users. An Operator can switch NGSI-LD on |
| civitas-core-platform#2542 | `@context` for each entity type of an available Data structure version; NGSI-LD attribute types; validation schemas for each payload form | — | The platform can build the `@context` of a Data structure version |
| civitas-core-platform#2543 | NGSI-LD Data storages in the portal and config adapter: one or more for each entity type of a Dataset, with one Data structure version for each type (AC-49); Pipeline sink that writes validated entities into the tenant of the Dataset | civitas-core-deployment#397, #2542 | A Data Architect fills an NGSI-LD Data storage from a Pipeline. No API yet |
| civitas-core-platform#2544 | Named API standard `NGSI_LD`; APISIX route with the NGSI-LD guard plugin (tenant header, contexts); OPA mapping of NGSI-LD paths; context backend for the `@context` documents (D11, also in civitas-core-deployment) | #2543 | Data Consumers read and query the entities of a released Dataset |
| civitas-core-platform#2545 | Write rules: validation against the Data structure, switch "Enable data writes" | #2544 | Data Consumers with write Permissions create, change and delete entities |
| civitas-core-platform#2546 | Temporal API through the named API | #2544 | Data Consumers read the history when the Operator switched it on |
| civitas-core-platform#2547 | Subscriptions: owner in the ID, manager Permission, anonymous subscriptions, allowlist in the portal, switch "Enable subscriptions" | #2544 | Data Consumers subscribe and manage their own subscriptions |
| civitas-core-platform#2548 | Lifecycle: subscriptions over unrelease and release, delete subscriptions, remove the data of a type, delete the Dataset, end of open data, loss of the read Permission | #2545, #2546, #2547 | All lifecycle steps of Epic 303 work with NGSI-LD |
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
    Then the broker keeps the data of each Dataset in its own schema of that database
    And the broker creates no further database
    And the database user of the broker needs no right to create databases

  # AC-3 · #2542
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
  Scenario: A Pipeline writes entities into the tenant of the Dataset
    Given a Pipeline of Dataset P with a Mapping to "ParkingSpot 1.0" and the NGSI-LD sink
    When the Pipeline processes a record with the local ID "42"
    Then the NGSI-LD Data storage of P holds the entity "urn:ngsi-ld:ParkingSpot:42"
    And Dataset W does not hold it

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
    Given Dataset W holds the entity "urn:ngsi-ld:WeatherObserved:1"
    When a Data Consumer of P requests that ID on the API of P
    Then the response is 404, the same as for an ID that does not exist

  # AC-11 · #2544
  Scenario: A query pattern finds only entities of the Dataset
    When a Data Consumer of P queries with idPattern ".*" on the API of P
    Then the response contains only entities of Dataset P

  # AC-12 · #2544
  Scenario: Blocked endpoints
    When a logged-in client calls /csourceRegistrations, /entityMap or /jsonldContexts on the API of P
    Then the response is 403
    And for an anonymous client the response is 401
    But GET /jsonldContexts/{id} with the context ID of an entity type of P gives the @context (AC-3)
    And GET /jsonldContexts/{id} with any other ID gives 404

  # AC-13 · #2544
  Scenario: A client cannot select another NGSI-LD tenant
    When a client sends the header "NGSILD-Tenant: <ID of W>" or "NGSILD-Tenant: other" to the API of P
    Then the platform replaces the header with the tenant of P
    And the response contains only entities of Dataset P

  # AC-39 · #2544
  Scenario: Entity types show only the own Dataset
    Given Dataset P holds 5 entities of type ParkingSpot
    And Dataset W holds 3 entities of type WeatherObserved
    When a Data Consumer of P requests GET /types?details=true on the API of P
    Then the response lists ParkingSpot
    And the response does not list WeatherObserved

  # AC-40 · #2544
  Scenario: Attributes show only the own Dataset
    When a Data Consumer of P requests GET /attributes on the API of P
    Then the response lists only attributes of entities of P

  # AC-41 · #2637
  Scenario: Linked entities of the own Dataset are embedded
    Given the entity "urn:ngsi-ld:ParkingSpot:42" of P has a Relationship to "urn:ngsi-ld:ParkingSite:1" of P with objectType "ParkingSite"
    And the write named the @context of ParkingSite and, last, of ParkingSpot
    When a Data Consumer of P requests the entity with join=inline on the API of P
    Then the response embeds "urn:ngsi-ld:ParkingSite:1"
    And with join=flat the list contains "urn:ngsi-ld:ParkingSite:1"

  # AC-59 · #2637
  Scenario: A join never returns an entity of another Dataset
    Given the entity "urn:ngsi-ld:ParkingSpot:42" of P has a Relationship with objectType to "urn:ngsi-ld:ParkingSite:7"
    And Dataset W holds "urn:ngsi-ld:ParkingSite:7", and P holds it too or not at all
    When a Data Consumer of P requests the entity with join=inline or join=flat on the API of P
    Then the response contains no entity of Dataset W

  # AC-14 · #2545
  Scenario: Create an entity
    Given a Data Consumer with DATASET_PAYLOAD_CREATE on Dataset P
    When the Data Consumer posts the entity "urn:ngsi-ld:ParkingSpot:43" with a valid payload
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
  Scenario: The same entity ID in two Datasets
    Given Dataset W holds the entity "urn:ngsi-ld:WeatherObserved:1"
    And WeatherObserved is also an entity type of P
    When a Data Consumer with DATASET_PAYLOAD_CREATE on P posts the entity "urn:ngsi-ld:WeatherObserved:1" to the API of P
    Then the response is 201
    And P and W each hold their own entity with this ID

  # AC-18 · #2545
  Scenario: Entities of another Dataset cannot be changed
    Given Dataset W holds the entity "urn:ngsi-ld:WeatherObserved:1"
    When a Data Consumer with all write Permissions on P sends an upsert, PATCH, PUT or DELETE for that ID to the API of P
    Then the entity in Dataset W does not change

  # AC-19 · #2545
  Scenario: A batch with one invalid entity
    When a Data Consumer of P sends /entityOperations/upsert with two valid entities and one with an unknown attribute
    Then the response is 400
    And the response names the invalid entity and the cause
    And no entity of the batch is stored

  # AC-20 · #2545
  Scenario: Only the own @context documents are accepted
    When a Data Consumer of P posts an entity with a @context that is not the context of a Data structure version of P or the NGSI-LD core context
    Then the response is 400

  # AC-43 · #2545
  Scenario: A write without @context gets the context of its entity type
    Given a Data Consumer with DATASET_PAYLOAD_CREATE on Dataset P
    When the Data Consumer posts a valid entity of type ParkingSpot without @context and without Link header
    Then the entity is stored with the terms of the context of "ParkingSpot 1.0"
    And GET /types on the API of P lists ParkingSpot

  # AC-44 · #2547
  Scenario: No limit on the number of anonymous subscriptions
    Given Dataset P is open data, "Enable subscriptions" is on, and P has 100 anonymous subscriptions
    When an anonymous client creates one more subscription on P with an expiry time within one hour
    Then the subscription is created

  # AC-21 · #2546
  Scenario: Read the history
    Given the Operator has switched the history on
    And the entity "urn:ngsi-ld:ParkingSpot:42" of P changed three times
    When a Data Consumer with DATASET_PAYLOAD_READ on P queries GET /temporal/entities/urn:ngsi-ld:ParkingSpot:42
    Then the response contains the three values with their time stamps

  # AC-22 · #2546
  Scenario: History of another Dataset is invisible
    When a Data Consumer of P queries the temporal API of P for an ID that only Dataset W holds
    Then the response is 404

  # AC-23 · #2546
  Scenario: History is off
    Given the Operator has switched the history off
    When a Data Consumer queries the temporal API of P
    Then the response says that the history is not available

  # AC-24 · #2547
  Scenario: Create and see the own subscription
    Given a logged-in Data Consumer C with DATASET_PAYLOAD_READ on P
    And the notification target is in the allowlist of the API of P
    When C creates a subscription on the API of P
    Then the response is 201 with a subscription ID that contains the identity of C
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
    When client C creates a subscription on P with a target that the allowlist of the API of P does not contain
    Then the response is 403

  # AC-30 · #2547
  Scenario: Notification target in a private network
    When the Data Owner adds "http://localhost:8080/" or "http://10.0.0.5/" to the allowlist of an API of P
    Then the portal rejects the entry
    And when client C creates a subscription with the target "http://127.0.0.1/x"
    Then the response is 403, because no allowlist entry matches it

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
  Scenario: Unrelease keeps the subscriptions, and no notification is sent
    Given Dataset P has active subscriptions
    When the Data Owner unreleases Dataset P
    Then the API of P is not reachable
    And no notification of P is sent, because no Pipeline and no client changes the data of P
    And the subscriptions and the data stay

  # AC-34 · #2548
  Scenario: Release again: the subscriptions work without a change
    Given Dataset P was unreleased with active subscriptions
    When the Data Owner releases Dataset P again
    Then a change of an entity of P sends notifications to the subscriptions of P

  # AC-35 · #2548
  Scenario: Loss of the read Permission deletes the subscriptions of the owner
    Given client C has an active subscription on P
    When the Tenant Admin removes C from the Group that gives DATASET_PAYLOAD_READ on P
    Then the platform deletes the subscriptions of C on P
    And C must create them again when C gets DATASET_PAYLOAD_READ on P again

  # AC-36 · #2548
  Scenario: End of open data deletes anonymous subscriptions
    Given Dataset P is open data with anonymous subscriptions
    When the Data Owner switches open data off for P
    Then the anonymous subscriptions of P are deleted

  # AC-37 · #2548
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

  # AC-45 · #2548
  Scenario: NGSI-LD switched off with an existing NGSI-LD Dataset
    Given Dataset P with an NGSI-LD Data storage and API is released
    And the Operator switches NGSI-LD off
    When the Data Owner unreleases P and then deletes P
    Then both succeed and P is deleted from the portal
    And the NGSI-LD steps of the sagas are skipped with a warning
    And the entities, history and subscriptions of P stay in the broker database

  # AC-46 · #2543
  Scenario: Two Pipelines write attributes into the same entity
    Given Dataset P has one NGSI-LD Data storage of type WeatherObserved
    And the Pipeline "Stammdaten" writes id, name and location from a SQL Data source into it
    And the Pipeline "Messwerte" writes id, dateObserved and temperature from an MQTT Data source into it
    When both Pipelines process a record with the local ID "station-12"
    Then the entity "urn:ngsi-ld:WeatherObserved:station-12" of P holds the attributes of both Pipelines
    And a record of one Pipeline does not remove an attribute that only the other Pipeline writes

  # AC-49 · #2543
  Scenario: Several NGSI-LD Data storages of a Dataset with different entity types
    Given Dataset P has an NGSI-LD Data storage "ParkingSpot 1.0" and an NGSI-LD Data storage "EVChargingStation 1.0"
    And the Pipeline "Parkplätze" writes ParkingSpot and the Pipeline "Ladesäulen" writes EVChargingStation
    When a client reads the entities through the named API of P
    Then it gets the entities of both types
    And a third NGSI-LD Data storage "ParkingSpot 1.0" in P, from another Pipeline, is accepted and writes into the same entities
    And an NGSI-LD Data storage "ParkingSpot 1.1" in P is rejected while P has a Data storage "ParkingSpot 1.0"
    And a client write through the API of P with any other entity type is rejected with 400

  # AC-50 · #2545
  Scenario: Data writes are off by default
    Given a Data Owner adds a named NGSI-LD API to Dataset P and does not change "Enable data writes"
    And P is released
    When a Data Consumer with DATASET_PAYLOAD_CREATE on P posts a valid entity to the API of P
    Then the response is 403
    And reads through the API of P still work

  # AC-51 · #2545
  Scenario: Data writes switched on for one named API
    Given Dataset P has the named NGSI-LD APIs "read" and "write"
    And the Data Owner switches on "Enable data writes" for "write" only
    When the Data Owner releases P
    Then before the release the portal shows that "write" accepts writes after the release
    And after the release a Data Consumer with DATASET_PAYLOAD_CREATE can create an entity through "write"
    And a write through "read" is rejected with 403

  # AC-52 · #2550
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

  # AC-53 · #2550
  Scenario: A shared Data storage asks only at the last node
    Given the Pipelines "A" and "B" write into the same NGSI-LD Data storage of P
    When the Data Architect removes the Data storage node from "A"
    Then the editor does not ask about the data
    And when the Data Architect then removes the node from "B", the editor asks

  # AC-54 · #2551
  Scenario: Two Pipelines write into one PostGIS table
    Given Dataset P has a PostGIS Data storage with the table "messwerte"
    When the Data Architect connects the Pipelines "A" and "B" to that Data storage
    Then both Pipelines write rows into "messwerte"
    And a record of one Pipeline does not remove a column value that only the other Pipeline writes

  # AC-55 · #2547
  Scenario: Subscriptions are off by default
    Given a Data Owner adds a named NGSI-LD API to Dataset P and does not change "Enable subscriptions"
    And P is released
    When a Data Consumer with DATASET_PAYLOAD_READ on P creates a subscription through the API of P
    Then the response is 403
    And an anonymous client of open data P gets 401

  # AC-56 · #2547
  Scenario: Subscriptions switched off for an API that has subscriptions
    Given the named NGSI-LD API of P has "Enable subscriptions" on and active subscriptions
    When the Data Owner switches it off and releases P again
    Then the subscriptions of P are deleted
    And creating a subscription through the API of P is rejected with 403

  # AC-57 · #2548
  Scenario: Unrelease reports success only when no write can change the data
    Given a client write to the API of P is running
    When the Data Owner unreleases P
    Then the route of P accepts no new request
    And the running write ends normally or with an error, without a rollback
    And the unrelease reports success only after the request timeout of the route has passed and the Pipelines of P are stopped

  # AC-58 · #2543
  Scenario: The Pipeline sink accepts a ready NGSI-LD entity
    Given Dataset P has an NGSI-LD Data storage with the type ParkingSpot
    And the source of a Pipeline gives ready NGSI-LD entities
    When a record is an entity of type ParkingSpot with the @context of "ParkingSpot 1.0" or without @context
    Then the sink writes it into the tenant of P, after the validation against "ParkingSpot 1.0"
    But an entity of another type, with another @context or with invalid values goes to the failure relationship

  # AC-60 · #2641
  Scenario: A Pipeline links entities of two types of the Dataset
    Given Dataset P has NGSI-LD Data storages with the types Quay and StopPlace
    And the Data structure of Quay has the Relationship refStopPlace
    And P holds the entity "urn:ngsi-ld:StopPlace:de:08111:6115"
    When a Pipeline writes a Quay record with refStopPlace "de:08111:6115"
    Then refStopPlace has the object "urn:ngsi-ld:StopPlace:de:08111:6115" and the objectType StopPlace
    And the entity names the @context of StopPlace and, last, of Quay
    And a request with join=inline on the API of P embeds the StopPlace
    But a Relationship to a type without a Data storage in P gets no objectType

  # AC-47 · #2549
  Scenario: A Pipeline write has the time of observation
    Given the history is on
    And the Data structure "WeatherObserved 1.0" has the DateTime attribute dateObserved
    And the Mapping of the Pipeline maps the source field "zeitpunkt" to dateObserved
    When the Pipeline writes a record with dateObserved "2026-10-15T23:50:47Z" and temperature 12
    Then every attribute of the record in the entity has observedAt "2026-10-15T23:50:47Z"
    And the entity still has the attribute dateObserved with the value "2026-10-15T23:50:47Z"
    And GET /temporal/entities/<id>?timerel=after&timeAt=2026-10-15T23:00:00Z returns the value 12 with its time

  # AC-48 · #2549
  Scenario: A Pipeline write without dateObserved gets no time of observation
    Given the history is on
    When the Pipeline writes a record without a value for dateObserved
    Or the Data structure has no attribute dateObserved
    Then the attributes of the record in the entity have no observedAt
    And the record is stored, not rejected
    And GET /temporal/entities/<id>?timeproperty=modifiedAt&timerel=after&timeAt=<before the write> returns the value
```

## 5. Edge cases

- **No data yet:** a query on a released Dataset with an empty Data storage
  returns an empty list, not an error. The first access to a tenant creates its
  schema (patch 0002), also a read.
- **Entity IDs:** a client sends any absolute URI as the ID (C1). The same ID in
  two Datasets gives two independent entities (AC-17). The Pipeline keeps a
  local ID that is a URN and makes `urn:ngsi-ld:<entityType>:<localId>` from
  any other local ID, so `de:08111:6115` gives a separate entity for each type.
  The Pipeline rejects a local ID with whitespace or one of `/ ? # % [ ]`, so a
  URL is no local ID.
- **Client sends its own `idPattern`:** the broker applies it inside the tenant
  of the Dataset. The gateway does not check or change it (AC-11).
- **Linked entity retrieval (`join`, `joinLevel`):** the broker follows a
  Relationship only when it has `objectType`, and looks for the target with the
  expanded type IRI; the write must therefore name the @context of the target
  type too (AC-41). The Pipeline does both for a Relationship `ref<Type>` when
  the Dataset has a Data storage of `<Type>` (AC-60). A Relationship can name an
  entity that only another Dataset holds. The broker does not find it in the
  tenant, so `join=inline` keeps only the ID and `join=flat` does not list it
  (AC-59).
- **`/types` and `/attributes`:** the broker answers them for the tenant of the
  Dataset (AC-39, AC-40).
- **One Pipeline has exactly one Data storage node** (config adapter
  `FlowPath.derive`). A Dataset with several entity types needs at least one
  Data storage node for each type. Several nodes may have the same type; they
  use the same Data structure version (AC-49).
- **Entity type names are fixed:** the type name of an NGSI-LD model must be
  defined clearly before the first release. A later change of the name of the
  same type is not possible. The attributes can change: a new Data structure
  version applies after unrelease, change and release (Epic 301 #14); existing
  entities keep their attributes (Q16). The release deletes the subscriptions
  of the type, because their `@context` is gone (D25).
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
  sets `observedAt` itself (D4). Values without `observedAt` are found with
  `timeproperty=modifiedAt`; with the default `observedAt`, `timerel` does not
  find them.
- **Late value** (`observedAt` older than the stored value): the newer write
  wins in the current value, as in every NGSI-LD broker; the history holds both
  values at the correct time. The same rule applies to Pipeline writes and API
  writes. Deviation from Epic 301 #7, #12 and 304 #4.
- **History recording fails:** the writer does not see the error. Deviation
  from Epic 304 #5.
- **Batch with an invalid entry:** the whole batch is rejected with 400 and the
  violations; nothing of it is written (AC-19).
- **Write without a type in the body** (`/attrs`, a PATCH of an entity without
  `type`): the gateway checks each attribute against the entity type whose
  `@context` of the request defines it last (declared there, value valid against
  its C4 schema); the broker stores the attribute under the term of that context. The
  default `@context` (AC-43) is added only when the Dataset has one entity type;
  with several types the client sends `Link` or `@context`, else 400 (D23). A
  write names its `@context` in the body or as `Link`, not both (400).
- **Mapping before a Data storage:** the Mapping outputs only its target fields;
  source fields that it does not map are not passed on (H-12). Known gaps: a
  nested or array target keeps its whole top-level field; a Mapping without
  fields or one that replaces the root is not projected.
- **Broker not reachable:** the API returns 503; the Pipeline sink retries a
  limited number of times and then routes the records to failure and shows the
  error.
- **Client pauses a subscription itself:** `isActive` is the choice of the
  client. The platform never changes it; it only deletes subscriptions (D22).
- **Subscription with `timeInterval`:** rejected with 400. It sends
  notifications without a change of the data, also when the Dataset is not
  released (D22).
- **Notification target with a public name that resolves to an internal
  address:** the gateway matches only the URL against the allowlist of the API;
  it does not resolve the host. The portal rejects internal hosts in allowlist
  entries, and the egress NetworkPolicy of the broker blocks private and
  cluster ranges (section 8). Both are required.
- **Broker not reachable during a release:** a Dataset with an NGSI-LD Data
  storage is not released (like the other Data storages); a Dataset without one
  is not affected (AC-37).
- **RECONCILE runs during a release** (D17): the authz-repository can show the
  Dataset as not released for a short time after `PROVISION` wrote its folder
  (restart of the authz-repository, Kafka lag). `RECONCILE` keeps a folder that
  is younger than the grace period (default 5 minutes), so the released Dataset
  keeps its `@context`. After the grace period, the folder of a Dataset that is
  still not released is deleted.
- **Subscriptions of a Dataset that is not released:** `RECONCILE` visits only
  the tenants that have a folder in the context store, which are the released
  Datasets (D21). Their subscriptions stay as they are: without a route and
  without Pipelines, nothing changes the data, so no notification is sent
  (D22). `RECONCILE` checks them again after the next release.
- **Deleted Dataset:** UNPROVISION deletes the entities, history and
  subscriptions of the tenant. The empty schema stays in the database (no API
  to delete a tenant; section 8).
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
- **Notifications carry the tenant:** Scorpio sends `NGSILD-Tenant: <Dataset
  ID>` with each notification of a named tenant (patch 0001). The Dataset ID is
  also part of the public API path, so this shows nothing new.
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
| create (`POST /entities`, batch create) | Payload | Dataset | `DATASET_PAYLOAD_CREATE`, and "Enable data writes" on for the API | anonymous, read-only clients |
| update (PATCH, merge, batch update) | Payload | Dataset | `DATASET_PAYLOAD_UPDATE`, and "Enable data writes" on | anonymous, read-only clients |
| upsert (`POST /entityOperations/upsert`) | Payload | Dataset | `DATASET_PAYLOAD_CREATE` **and** `DATASET_PAYLOAD_UPDATE`, and "Enable data writes" on | clients with only one of them |
| replace of an entity (PUT `/entities/{id}`) | Payload | Dataset | `DATASET_PAYLOAD_UPDATE`, and "Enable data writes" on | anonymous, read-only clients |
| replace of an attribute (PUT `/entities/{id}/attrs/{attr}`) | Payload | Dataset | `DATASET_PAYLOAD_UPDATE`, and "Enable data writes" on | anonymous, read-only clients |
| delete entity or attribute, batch delete | Payload | Dataset | `DATASET_PAYLOAD_DELETE`, and "Enable data writes" on | anonymous, read-only clients |
| create, read, change, delete own subscriptions | Subscription | Dataset | login + `DATASET_PAYLOAD_READ` (owner), and "Enable subscriptions" on for creating | other clients (404) |
| create anonymous subscription | Subscription | Dataset | anonymous, only on open data, only create, and "Enable subscriptions" on | private Datasets |
| list and delete all subscriptions of the Dataset | Subscription | Dataset | **new** `DATASET_SUBSCRIPTION_MANAGE` | everybody else |
| Context Source Registrations, entity maps, stored contexts | broker | – | nobody | everybody (403; anonymous 401) |
| read `@context` of an entity type of an available Data structure version (`GET …/jsonldContexts/{id}` on a named API of the Dataset; AC-3, AC-12) | Dataset | Dataset | Group with `DATASET_PAYLOAD_READ`; anonymous when open data | everybody else |

- **New Permission:** `DATASET_SUBSCRIPTION_MANAGE` (type DATA, Scope Dataset).
  The default Roles **Data Steward** and **Data Owner** get it; the other
  default Roles do not. A Tenant Admin can give it to other Roles.
- **Tenant boundary:** one installation has one Tenant. Each Dataset is one
  NGSI-LD tenant of the broker (one schema). The gateway sets the tenant from
  the route of the Dataset and overwrites any client value (AC-13). The
  Permission check is the same as for STA and OWS: the Dataset in the path and
  the operation (11.4).

## 7. Security and compliance

- TR-03187 requirements that apply: access control on every API request,
  input validation, protection of internal networks (SSRF) for notification
  targets, audit of write access, hardening of the broker image. Review by the
  security architect before the design is approved.
- Triggers from the Secure Development Guide, section 4: authorization (new
  Permission, new enforcement in the API gateway), new external interface
  (NGSI-LD API, outgoing notifications), separation of Datasets in one broker
  (one tenant for each Dataset), patches of a third-party component. Involve
  the security team.
- Separation of Datasets: the broker keeps each Dataset in its own schema
  (patch 0002). The gateway sets `NGSILD-Tenant` on every request to the
  broker; the client value is overwritten. Only APISIX, NiFi and the config
  adapter reach the broker (NetworkPolicy). A tenant schema that is not complete
  is never used (fail closed, patch 0002), because its `search_path` ends with
  `public`.
- Personal data: the subscription ID contains the identity (`sub`) of the
  owner; only the owner and the manager see it. Entity data can contain
  personal data, as with STA and OWS.
- Secure defaults: NGSI-LD off; writes and subscriptions off for each API;
  allowlist of notification targets empty (no subscription possible until the
  Data Owner adds a target); private and cluster-internal hosts never accepted
  in the allowlist; anonymous subscriptions at most one hour (Helm value). There
  is no limit on their number (Q18); the Operator limits the request rate
  (APISIX global rule). The history is on by default (D-e).
- Notification targets: the portal (backend and frontend) checks the allowlist
  entries with one rule set (E5); a `*` matches one or more whole host labels,
  never a part of a label; internal hosts and private addresses are rejected.
  At request time OPA matches the target URL against the allowlist of the API;
  there is no DNS lookup at the gateway. The egress NetworkPolicy of the broker
  is required as the second line (names that resolve to internal addresses, DNS
  rebinding).
- Logs: the owner part (`sub`) of subscription IDs is masked; broker response
  bodies are not written into logs or saga errors. The OPA decision log records
  the NGSI-LD decisions; the OPA input holds no attribute values and no query
  values.

## 8. Operator impact

- New Helm values (secure default in brackets): NGSI-LD on/off (off), history
  on/off (on, D-e), database connection of the broker (none; required when
  NGSI-LD is on), maximum lifetime of anonymous subscriptions (1 hour), Kafka
  topics with an installation prefix. There is no value for the number of
  anonymous subscriptions (Q18).
- The broker image comes from the platform (Q22): Scorpio 6.0.1 with the
  patches in `scorpio/patches` (0001 Q23, 0002 one schema for each tenant,
  0003 contexts of tenant subscriptions). The chart sets
  `SCORPIO_TENANT_ISOLATION=schema`; it is no Operator value.
- One value, several consumers: the history switch goes to the broker, to
  the config adapter and to the plugin metadata of `ngsi-ld-guard` (written by
  the configuration job of the deployment; a change applies to every route
  without a release); the broker URL goes to the config adapter (upstream of
  the routes) and to the plugin metadata (`broker_url`); the public API base
  URL goes to the config adapter (context base of the plugin, `previewUrl` of
  the context links). The Helm
  chart sets each from one value, so they cannot differ.
- The access log of the gateway shows the owner part of a subscription ID (the
  user ID) as `***`: a log format with two `map` variables of the APISIX
  configuration (dev environment: `apisix_conf/config.yaml`; deployment value).
- The egress NetworkPolicy of the broker (no private, link-local and cluster
  ranges) is required, not optional.
- The Operator provides **one** PostgreSQL database with PostGIS for the
  broker. The database user of the broker owns this database: it creates and
  drops the tenant schemas. It needs no `CREATEDB` and no superuser. PostGIS is
  installed once in the schema `public`. Do not create other tables or
  functions in `public` of this database: a tenant schema must have the same
  objects as `public` (patch 0002).
- A deleted Dataset leaves an empty schema `ngb_<hash>`. To remove it, the
  Operator deletes its row from the table `tenant` and drops the schema, in one
  transaction (`scorpio/patches/README.md`).
- Switching NGSI-LD off does not delete NGSI-LD data. To remove it, delete the
  NGSI-LD Datasets before switching off, or drop the broker database after
  switching off. Datasets can still be unreleased and deleted when NGSI-LD is
  off (AC-45).
- Backup: the broker database follows the backup of the Operator.
- Upgrade note for all Data storages (H-12, release notes): a Mapping outputs
  only its target fields. PostGIS no longer writes an unmapped source field that
  has the name of a column; a Pipeline that filled an UPSERT key column only
  that way sends those records to the error sink after the upgrade.
- Migration and upgrade path: none; new component. Switching the history on
  later records from that time on, without back-fill.
- Resource footprint: Scorpio all-in-one, one replica (the history works with
  one replica only), topics in the existing Kafka. The first access to a tenant runs
  the migrations of Scorpio in its schema (about one second). Values come from
  the PoC.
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

Answered questions are in the Decision log.

- [ ] Q8 Does the configuration of the guard plugin (C3, with the validation
  schemas) fit into the route configuration of APISIX for large Data
  structures? — PoC
- [ ] Q12 Minimum for `throttling` of subscriptions?
  Proposal: none in this feature; measure the load in the PoC. — Developer
- [ ] Q17 D-f: all saga workflows must be event-driven, not driven by a timer.
  Which events delete a subscription when a Data Consumer loses the
  read Permission (Assignment, Group membership, role change) or open data
  ends? The platform has no events for Assignment and membership changes. Until
  this is decided, RECONCILE runs as a Flowable timer (default 1 min). —
  Product Owner, Architecture board

## 10. Decision log

| Date | Decision | Reason | Decided by (role) |
|---|---|---|---|
| 2026-10-14 | Scorpio completely, including the Temporal API and the subscriptions | No own history store, no own temporal adapter | Developer (concept owner) |
| 2026-10-30 | D18: each Dataset is one NGSI-LD tenant of Scorpio; the tenant name is the Dataset ID. All tenants are schemas in one database (patch 0002, `SCORPIO_TENANT_ISOLATION=schema`); the database user owns the database and needs no `CREATEDB`. In schema mode the first access to a tenant, read or write, creates its schema, so a Dataset without data reads as empty. A tenant schema that does not have all objects of `public` is never used (fail closed). The guard plugin sets `NGSILD-Tenant` on every request to the broker and overwrites the client value; config-adapter-ngsild and the NiFi sink send it themselves. Patch 0003 makes subscriptions of a named tenant survive a restart of Scorpio. Rejected: one database for each tenant (upstream; Operators cannot manage it); one shared tenant with the Dataset in every ID (prefix rules for path, query, `idPattern`, body, batch and response, response filters for `join`, own answers for `/types` and `/attributes` at the gateway: much security-relevant code) | The broker separates the Datasets itself; the gateway decides the Permission like for STA and OWS; one database for the Operator | User |
| 2026-10-30 | D19: entity IDs and subscription IDs carry no Dataset. An entity ID is any absolute URI (C1); the Pipeline keeps a local ID that is a URN and makes `urn:ngsi-ld:<entityType>:<localId>` from any other local ID. Subscription ID `urn:ngsi-ld:Subscription:<owner>:<localId>` (C2) | The tenant separates the Datasets; standard IDs from v1 brokers and Smart Data Models examples work unchanged | User |
| 2026-10-14 | Enforcement in an own APISIX plugin in Lua for what the path and method cannot decide (D10) | No extra service | Developer |
| 2026-10-14 | The config adapter writes the data of the plugin into the route: Dataset ID, allowlist, maximum lifetime, entity types, validation schemas (C3) | No call to OPA or portal-backend for the configuration of each request | Developer |
| 2026-10-14 | Client writes are validated against the Data structure; schemas come from Model Forge | Same data quality as through the Pipeline | Developer |
| 2026-10-14 | All payload forms that GS CIM 009 V1.9.1 allows for an operation | Standard conformance | Developer |
| 2026-10-14 | Subscriptions: owner in the ID, managers through the standard API | Complete standard API | Developer |
| 2026-10-14 | Loss of Permission, end of open data, "Enable subscriptions" off: the platform deletes subscriptions on events (D22); no check before each notification | The owner has no token at delivery time | Developer, to the Product Owner |
| 2026-10-14 | History with Scorpio, one global switch in the Helmfile; first only the Temporal API; unlimited retention | Lean variant; dashboard views later | Developer, to the Product Owner |
| 2026-10-14 | Only the lean variant is built; parts of `feat/ngsi-ld` are reused | The full variant exists already | Developer |
| 2026-10-14 | Own Permission `DATASET_SUBSCRIPTION_MANAGE` (DATA, Scope Dataset) for the subscription manager; default Roles Data Steward and Data Owner. Rejected: manager = `DATASET_PAYLOAD_DELETE` | Coupling to a Payload Permission would make every technical client with delete rights a manager, with sight of all targets and owner IDs; this cannot be removed separately | Developer |
| 2026-10-14 | Closed world: writes accept only the `@context` of the Data structures of the Dataset and the NGSI-LD core context; no context of the source, no fallback URL. A foreign context becomes a Data structure first (later Model Forge import, out of scope) | Validation needs known terms; the platform loads no foreign URLs (no SSRF); the meaning of data does not depend on foreign servers | Developer, to the Product Owner |
| 2026-10-14 | The spec keeps its position on the deviations from the Epics D-a to D-h and gives them to the Product Owner (decided 2026-10-19, below) | Reasons in the Product Owner discussion | Developer, to the Product Owner |
| 2026-10-14 | Loss of read Permission, end of open data, expiry, unrelease: periodic RECONCILE (Flowable timer → adapter `ngsild`), owner rights from `authz-repository`; interval as Helm value | No events exist for Assignment or membership changes; one mechanism covers all cases; fits ADR 031 | Developer |
| 2026-10-14 | Validation schemas (JSON Schema 2020-12) generated by the config adapter from the inlined Data structure version and the NGSI-LD attribute types, shipped in the route configuration (C4) | Model Forge emits no events (ADR 052); the saga already carries the inlined Data structure | Developer |
| 2026-10-15 | E1: PRUNE runs in the create saga (release), only with an NGSI-LD Data storage, not in the update saga. A change of the entity type deletes the data of the old type at the next release (AC-37). Removing a provisioned Data storage stays blocked (platform rule for all Data storages) | Data storages change only through unrelease, change and release; a broker call in every Dataset update would make all updates depend on the broker | Developer, to the Product Owner |
| 2026-10-15 | E2: the egress NetworkPolicy of the broker is a required part of civitas-core-deployment#397. The gateway matches the target URL of a subscription against the allowlist of the API, without a DNS lookup | The allowlist names the hosts that the Data Owner trusts; the network blocks internal addresses also when a public name resolves to them | Developer, to the security architect |
| 2026-10-15 | E3: with NGSI-LD off, stage and release of a Dataset with an NGSI-LD Data storage or API are rejected; the reconcile timer runs without error | A Dataset must not start a saga for a broker that does not exist | Developer |
| 2026-10-15 | E4: a write without `@context` gets the context of its entity type from the plugin (AC-43) | Without it, Scorpio expands the terms with the default vocabulary, and queries and `/types` miss the entity | Developer |
| 2026-10-15 | E5: one rule set for allowlist entries in portal-backend, portal-frontend and the gateway check; `*` matches whole labels only. The portal is stricter for some entry forms (marked `portalValid: false` in the shared test vectors `t/target-cases.json`) | Different rules confuse the Data Owner and let partial-label matches through; safe default at the entry point | Developer |
| 2026-10-15 | E6: the Pipeline validates values with the same value schemas as the gateway (AC-6) | Same data quality on both write paths | Developer |
| 2026-10-15 | E8: AC-12 gives 401 for anonymous clients; PUT of one attribute needs only UPDATE; `POST /temporal/entityOperations/query` is allowed as READ; Helm sets the history switch and the API base URL from one value each | Standard behaviour and consistent configuration | Developer |
| 2026-10-15 | G-4: with NGSI-LD off, unrelease and delete of an NGSI-LD Dataset work; the NGSI-LD saga steps are skipped with a warning when the `ngsild` handler is not registered; the data stays in the broker database (AC-45, section 8). Rejected: blocking the switch-off while NGSI-LD Datasets exist; failing with a message (blocks the Data Owner) | The Data Owner must always be able to clean up; the broker database is the Operator's | Developer |
| 2026-10-15 | H-2: only the subscription create is limited to anonymous callers on open data (`_open_data_anonymous_only`); the open-data POST queries stay open for logged-in callers without READ, like GET | Reads of open data are for everybody; only the subscription has an owner and limits | Developer |
| 2026-10-15 | H-12: a Mapping outputs only its target fields; the NGSI-LD sink rejects unknown fields (AC-6). PostGIS no longer writes an unmapped source field that has the name of a column; this goes into the release notes. Two gaps of the projection stay documented (nested or array targets; a Mapping without fields or one that replaces the root; F12) | Nothing but the target may come out of a Mapping; the deep projection needs the deep target structure | Developer, Product Owner (F12) |
| 2026-10-15 | H-13: the editor offers format `uri` for String attributes, so Relationships can be modelled. F11: no own field type URI for now | Without it the typing rule `ref…` + `format: uri` cannot be used from the portal | Developer, Product Owner (F11) |
| 2026-10-15 | E10: several Pipelines may write into one NGSI-LD Data storage (AC-46). The rule "a Data storage belongs to one Pipeline" does not apply to NGSI_LD; the other Data storages keep it. Rejected: one Pipeline with several Data sources (rebuild of the flow planner for all Data storages) | Master data and measurements of one thing come from different Data sources (SQL, MQTT) and belong into one entity, e.g. a `WeatherObserved` with its `location` and its measurements. NGSI-LD merges the attributes of an entity (upsert with `options=update`) | Developer, Product Owner |
| 2026-10-15 | AC-46 and E6: when an NGSI-LD Data storage is the target of several Pipelines, the config adapter does not set `Required Attributes` of `PutNgsiLdEntity`. Value checks stay. With one Pipeline, required attributes are checked | Otherwise every partial record would be rejected; same rule as the gateway for upsert with `options=update` | Developer |
| 2026-10-19 | F15: deleting a Data storage that a Pipeline still writes into returns 409, for all Data storage types. F16: API change `DataSinkOutputDTO.pipelineId` → `pipelineIds` (list); frontend adapted, `openapi.yaml` follows through the CI bot; release notes (F13, F16) | A Data storage can have several Pipelines; deleting it would break them; #2550 is the way to remove it | Product Owner |
| 2026-10-16 | E11: new work item #2549. The Pipeline sink sets `observedAt` on every attribute of the record from the attribute `dateObserved` (convention, no configuration); the time comes from the source through the Mapping. A record without `dateObserved` gets no `observedAt` (AC-48, N3). `dateObserved` stays an attribute. Rejected: a configurable time attribute; a reserved Mapping target `observedAt` (exception from H-12); rejecting records without the value (breaks partial records of AC-46) | Without `observedAt`, Temporal API queries with `timerel` return nothing; the source knows the time of the measurement, not the Pipeline. The time of receipt must not look like a time of observation (Epic 301 #7, 304 #3) | Developer |
| 2026-10-19 | `PUT /entities/{id}` (replace of an entity) needs only `DATASET_PAYLOAD_UPDATE`. Upsert needs CREATE and UPDATE | Replace does not create an entity (GS CIM 009); Epic 300: "replacement operations require payload update permission" | Developer |
| 2026-10-19 | API writes and Pipeline writes behave the same: same checks against the Data structure, same known entity types and `@context`, same rule for late values | Data in one Data storage must not depend on the write path | Developer |
| 2026-10-19 | AC-49: all NGSI-LD Data storages of a Dataset write into its tenant; one named API shows all types. No other type is accepted, on the Pipeline or the API. The allowlist of notification targets belongs to the named API (R-49) | "One NGSI-LD storage per Dataset" of Epic 301 is met: all data of a Dataset are in one tenant of the broker. For the user, several Data storage nodes with the same or different models are the simple view. Remaining deviation from the Epics: only modelled types (D-b) | Product Owner |
| 2026-10-19 | AC-2: the broker database comes from the platform deployment or from the Operator | Both are valid for operation | Product Owner |
| 2026-10-19 | AC-3: the `@context` has the access rules of the Dataset; anonymous only for open data | The model of a Dataset that is not open data must not be public | Product Owner |
| 2026-10-19 | D-h: the spec follows the delivery behaviour of Scorpio (section 5) | Behaviour of the broker; a patch of Scorpio for it is not worth the cost | Developer |
| 2026-10-19 | N1: each named NGSI-LD API has the switch "Enable data writes", off by default, effective after release; the portal shows the change before the release (AC-50, AC-51). No switch "Require authentication for data writes": writes always need a login, also on open data (AC-16) | Anonymous writes make the platform an open file store; without an identity there is no audit (TR-03187). Deviation from Epic 300 | Product Owner |
| 2026-10-19 | D-b: closed world on both write paths. Only modelled entity types and the `@context` of the Data structures and the core context. Type names must be defined clearly; a later change of the same type is not possible (Q16) | Same data quality on API and Pipeline; no foreign URLs loaded. Deviation from Epics 300, 301 #1, #3 | Product Owner |
| 2026-10-19 | D-c: the last write wins on both write paths (no comparison of `observedAt` before a write). #2549: `dateObserved` (Smart Data Models convention) is the source of the time of observation | Standard behaviour of every broker; API and Pipeline behave the same | Product Owner |
| 2026-10-19 | D-e: one global history switch, default **on** (Helm `ngsild.history.enabled: true`). D-d: "pipeline failures" means errors when the current value is written; errors of the history are not shown, because Scorpio builds the history itself from every write | The history is a main reason for NGSI-LD; Scorpio's history logic is internal to the broker | Product Owner |
| 2026-10-19 | D-i: removing a Data storage node asks whether its data is deleted (#2550); yes deletes data (and history) on save, no keeps the data for a new node with the same model. Only the last node of a shared Data storage asks. For all Data storage types, own MR | Start again without deleting the Dataset (Epics 300, 301 #15–18, 303, 304), one rule for all Data storages | Product Owner |
| 2026-10-19 | #2551: several Pipelines may also write into one PostGIS table; own MR after this feature | Same need as AC-46 for NGSI-LD | Product Owner |
| 2026-10-19 | N4 (assumption): "cancels unfinished writes" means: after unrelease the route takes no new request; a running request ends normally or with an error, without a rollback; the unrelease saga reports success after the request timeout and when the Pipelines are stopped (AC-57) | Scorpio has no cancel for a running request; the result is the same for the client | Product Owner (as assumption) |
| 2026-10-19 | D-f (Q17): saga workflows should be event-driven, not timer-driven. Interim: RECONCILE stays a timer with a short interval, default 1 min | Smaller time window now; the event design needs the Architecture board | Product Owner |
| 2026-10-19 | D-g: each named NGSI-LD API has the switch "Enable subscriptions", off by default, also for Datasets that are not open data (AC-55, AC-56) | Subscriptions only where the Data Owner wants them | Product Owner |
| 2026-10-19 | Q16: only the type name is fixed after the first release; the attributes can change with a new Data structure version | Type names are part of the API and of the `@context`; attributes develop | Product Owner |
| 2026-10-19 | Q18: anonymous subscriptions are limited in time only (default 1 h); no limit on their number for each Dataset (AC-44) | "Enable subscriptions" (off by default) already limits where subscriptions exist | Product Owner |
| 2026-10-19 | Q19: the Pipeline sink also accepts ready NGSI-LD entities from the source (Epic 301 #2), under the closed world (AC-58) | Imports from v1 brokers without a Mapping; same data quality | Product Owner |
| 2026-10-19 | D1 (Q20, AC-3): clients get the `@context` through the named API at the standard endpoint `GET …/ngsi-ld/v1/jsonldContexts/{id}`; the guard plugin answers it for the context IDs of the Dataset from the context backend (D11, D16); OPA maps it to READ. Rejected: a Dataset path in portal-backend with its own check (second authorization path next to OPA); a public context (PO decision AC-3). Known limit: a JSON-LD tool that loads the context without a token gets 401 on a Dataset that is not open data | The route already has the access rules of the Dataset; the path names the Dataset; standard endpoint | Developer (design) |
| 2026-10-19 | D2: the namespace of the term IRIs is the logical Data structure URN (without version and API domain) + `#`. Rejected: an IRI with the API base and the versioned URN (a new version or domain changes every IRI, data become invisible); a namespace for each type name (two Data structures with one type name get one meaning) | IRIs must stay stable across versions and domains; location and meaning of a context are separate | Developer (design) |
| 2026-10-19 | D3 (#2549): the config adapter sets `Observed At Field` = `dateObserved` only when the Data structure version has `dateObserved` as String with format `date-time`; `dateObserved` stays an attribute; the sink converts the value to UTC for `observedAt` and sets it on every attribute of the record; an invalid value sends the record to failure. Rejected: any `date-time` attribute as the source (ambiguous); keep the offset (mixed time scales in the history) | AC-47, AC-48; one time scale for `timerel` | Developer (design) |
| 2026-10-19 | D4 (AC-58): a writer that sends NGSI-LD sets `observedAt` itself. API writes and ready entities from a source keep their `observedAt`; nothing is added or converted, only its format is checked. The `dateObserved` convention applies only to flat Pipeline records. Rejected: the plugin sets `observedAt`; the sink adds it to ready entities | "API and Pipeline behave the same" for the two NGSI-LD paths; a flat record has no other way to give the time | Developer (design) |
| 2026-10-19 | D5: several NGSI-LD Data storage nodes of a Dataset may have the same entity type, from one or several Pipelines. No database constraint on the type | All of them write into the one tenant of the Dataset; "several Data storage nodes with the same or different models are the simple view" (Product Owner) | Developer |
| 2026-10-19 | D6: all NGSI-LD Data storages of one Dataset with the same entity type use the same Data structure version; otherwise the portal rejects the save (409). Rejected: different versions, the gateway accepts the attributes of all of them | The plugin, the `@context` and the validation need one rule set for each type | Developer |
| 2026-10-19 | D7: APISIX has a deny route `/v1/contexts/*` (404) above the portal-backend route `/v1/*`, as defence in depth: the `@context` documents are never served by portal-backend on a public path | The portal-backend route `/v1/*` would otherwise expose any context endpoint to every logged-in user | Developer (design) |
| 2026-10-20 | D8: each entity type has its own `@context`, ID `<Data structure version URN>:<entity type>` (one path segment; the URN ends with a version, a type has no colon). Public path `…/jsonldContexts/{id}` (C8). The context holds an explicit term for the entity type and for each attribute; no own `@vocab`. Rejected: core context first (forbidden: it must come last and is `@protected`); the types of all sinks in the context of the version (the document would change and Scorpio and clients cache it); `entityType` equal to the model title | The core context v1.9 sets `@vocab` to the NGSI-LD default namespace and comes last, so an own `@vocab` has no effect; a type that is no term would expand to the default namespace | Developer |
| 2026-10-20 | Q22: **P1** — the guard plugin is a small image of civitas-core-platform (`ngsi-ld-guard`, Lua files below `/opt/civitas/apisix-plugins`, never run). An init container of the APISIX pod copies them into an emptyDir; APISIX mounts it read-only and loads it through `extra_lua_path`. **S1** — the Scorpio image is built in the civitas-core-platform pipeline from the pinned source (6.0.1) with the patches in `scorpio/patches`, distroless, non-root, `linux/amd64` and `linux/arm64`, scanned and published (`scorpio`). Both carry the version of the repository; the deployment changes them only at release. Rejected: own APISIX image, a copy of the Lua files in the deployment repository, a Helm chart with a ConfigMap, download at pod start, Kubernetes image volumes; for Scorpio: a separate repository, the upstream image (not hardened, amd64 only, no patches) | One source of the plugin code, versioned and scanned like the other platform images; same pattern as `nifi-extensions`; container image guidelines | Architecture board |
| 2026-10-20 | Q23 option A: the `jsonldContext` of a subscription is the context URL in both directions. Patch 0001 of the Scorpio image: Scorpio keeps the `jsonldContext` of the client as the URL of the notifications (`Link`, `@context`) and of `GET /subscriptions/{id}`; it never loads it (create, notification), and it compacts with the context of the request. The patch also sets the `Link` header after a PATCH and sends the tenant header with the notifications of a named tenant. Contract with the plugin: on create, body `jsonldContext` = public URL, no body `@context`, `Link` = internal URL of the same document, `Content-Type: application/json`; on PATCH, no `jsonldContext` and no `@context` in the body, `Link` = internal URL of the stored document. Rejected: B (relay route for notifications, more SSRF surface), C (known limit), APISIX routes by the source of the caller (the notification does not pass APISIX) | The same URL in both directions; the public URL needs credentials, so the broker must not load it | User |
| 2026-10-20 | D9: names that the NGSI-LD core context v1.9 defines keep their core IRI; the context document gives them no own term. Member names of an NGSI-LD entity or attribute (`value`, `object`, `objectList`, `objectType`, `languageMap`, `vocab`, `json`, `valueList`, `observedAt`, `createdAt`, `modifiedAt`, `deletedAt`, `datasetId`, `instanceId`, `unitCode`, `scope`, `lang`, `previous…`) are rejected as attribute names. An entity type must not be a core term. The six terms of the core context v1.9 that Scorpio 6.0.1 does not define (`EntityMap`, `entityMapLifetime`, `jsonldContext`, `lastN`, `ngsildConformance`, `splitEntities`) are also rejected as attribute names. Other core terms (`description`, `status`, `location`, …) stay allowed as attributes, with the core IRI (`name` is no core term). Check the list again when Scorpio is updated. Rejected: reject all core terms as attributes; core context first (forbidden) | The core context wins for its terms; member names make the entity ambiguous; core names for standard attributes give interoperability | Developer |
| 2026-10-21 | Q10: Scorpio uses the plain internal Kafka listener, like the other components. SASL/SCRAM and ACLs for Scorpio come with civitas-core-deployment#333. Deviation from ADR 043 stays open until then | The concept for authentication and ACLs of the platform Kafka is open and not implemented | Developer |
| 2026-10-30 | D10: OPA decides authorization only, in two calls. (1) The `opa` plugin of the route calls `civitas/authz` like on every STA and OWS route: the Dataset ID in the path and the operation give the Permission (`providers/frost_server.rego`, `data.json`); the route labels of the switches (D20) are part of it. Every NGSI-LD request gets this call, and entity, query, temporal and context requests get no other decision. (2) For subscription requests only, the guard plugin asks `civitas/ngsild/decision` (C11) for the owner model: own subscription or manager Permission, the owner part of a new subscription ID, the `expiresAt` maximum of anonymous subscriptions and the visible subscriptions of a list. The plugin does input validation before any decision, like a backend checks a request body: keys, values against C4, entity type of the Dataset, declared and required attributes, own contexts and `Link` context, the form of a notification target (400), and the match of the target against the allowlist of the API (403). The history switch is configuration of the plugin (503). OPA not reachable → 503. The OPA input holds no attribute values and no query values; `mask.rego` masks the owner part of subscription IDs. Rejected: validation and the allowlist match in Rego (they do not depend on the caller; a URL parser in Rego duplicates the portal and the plugin); the guard replaces the `opa` plugin (the Permission path would differ from STA and OWS); OPA fetches C3 with `http.send` | APISIX is the PEP and OPA the PDP for authorization (ADR 023, 032). The Permission works exactly as for the other APIs of a Dataset; content checks stay with the component that parses the content | User (to confirm by the Architecture board) |
| 2026-10-22 | Q9: exception from ADR 044 for the guard plugin approved. The plugin parses the body of requests to Scorpio and gives the facts to OPA (D10). Conditions: an allowed and a blocked Rego test for every rule, Lua parser tests with the attack list (11.8), a CI job for both, the NetworkPolicy for Scorpio, review by the security architect | Scorpio has no own authorization; OPA decides every rule (ADR 023, 032 met); the residual risk is a parser difference, which the conditions limit | Architecture board |
| 2026-10-22 | Q14: a separate context backend on NGINX serves the `@context` documents. Clients load them through the named API (`GET …/jsonldContexts/{id}`, OIDC, OPA READ; AC-3, AC-12). Scorpio, NiFi and the plugin load them directly from it. No own ADR (Q24) | The `@context` documents are not served by portal-backend on the data path; no endpoint without authentication in portal-backend | Architecture board |
| 2026-10-22 | D11: (1) one folder for each released Dataset with an NGSI-LD Data storage, `/<datasetId>/<URN>:<type>`, one document for each entity type of its NGSI-LD Data storages. (2) All internal readers use this internal URL: Scorpio, the NiFi sink and the guard plugin (C3). APISIX keeps the deny route `/v1/contexts/*` (D7). (3) config-adapter-ngsild writes and deletes the documents with WebDAV. NGINX has two listeners: read (GET, HEAD only) for APISIX, Scorpio and NiFi; write (PUT, DELETE, MKCOL) with Basic Auth from a Secret. A NetworkPolicy allows only config-adapter-ngsild on the write listener. (4) The release saga writes the folder before the route and the Pipelines start; a failed write fails the release (compensation). Unrelease and delete remove the folder after the Pipelines and the route stopped. (5) One replica with a PVC (ReadWriteOnce). Rejected: a separate public route to the backend (second set of access rules next to D1); only Scorpio on the backend (two sources of one document); a new config adapter; one listener without authentication (network origin is a weak identity); several replicas with ReadWriteMany (not every Operator has it) or with emptyDir (the adapter must write to every pod) | One source of the documents; write access only for one component with its own credentials; the lifecycle follows the release of the Dataset, so a Dataset that is not released has no `@context` | Architecture board, Developer |
| 2026-10-22 | D12: portal-backend puts the finished `@context` document of each NGSI-LD sink into the release payload (C13); config-adapter-ngsild only writes it. Rejected: the adapter builds the document from the inlined model (second builder that must stay equal) | One builder | Developer |
| 2026-10-22 | D13: in `dataset-create.bpmn` the NGSI-LD steps `PROVISION` and `PRUNE` come before `CREATE_ROUTE`, so the documents exist before the route and the Pipelines start (D11 point 4). A failed write fails the release; the compensation deletes the folder | D11 requires the documents before the route | Developer |
| 2026-10-22 | D14: `RECONCILE` lists the folders on the write listener and deletes each folder whose Dataset is not released or unknown in authz; it cannot write missing documents, because it has no source for them. The PVC keeps the documents over restarts. The plugin answers 502 and logs an error when the backend has no document for an ID in C3. Repair: unrelease and release (operator note). Rejected: the adapter keeps a copy in its database | Documents of an AVAILABLE version never change; a loss needs a lost PVC | Developer |
| 2026-10-22 | D15: the context backend uses the upstream NGINX image without root (`nginx-unprivileged`), pinned by digest, with the standard WebDAV module and a configuration from a ConfigMap; no platform image | Upstream image is maintained, multi-arch and runs without root; no own code in the image | Developer |
| 2026-10-22 | D16: `serve_context` of the plugin is the path for clients (OPA decides, then the plugin reads from the read listener); no separate APISIX route to the backend. The internal URL contains the Dataset folder (C3, NiFi, `ScorpioClient`) | Same access rules and code path as D1 | Developer |
| 2026-10-22 | D17: `RECONCILE` keeps the folder of a Dataset that is not released when the folder is younger than a grace period: `ngsild.context.reconcile.grace`, default `PT5M`. The age is the modification time of the folder in the listing of the write listener; `PROVISION` writes the folder again, so its time is new after each release. Without a modification time the folder is kept. Rejected: delete only after two runs in a row (state in the adapter); check a running saga (the ngsild adapter needs Flowable); accept with an operator note | The authz-repository can be behind the saga for a short time; a deleted folder of a released Dataset is not repaired by `RECONCILE` (D14) | Developer |
| 2026-10-30 | D20: the switches "Enable data writes" and "Enable subscriptions" of a named API are route labels (`civitas-ngsild-writes-enabled`, `civitas-ngsild-subscriptions-enabled`, C14). The `opa` plugin (`civitas/authz`) denies the switched-off operations in the same decision as the Permission: 403, or 401 without credentials. "Enable data writes" off: every method except GET on `/entities`, `/entities/{id}`, `/entities/{id}/attrs[/{attr}]`, and the batch operations `create`, `upsert`, `update`, `merge`, `delete`; queries and the Temporal API stay readable. "Enable subscriptions" off: `POST /subscriptions` and `PATCH /subscriptions/{id}`; GET and DELETE stay | A switch of the API is a fact of the route, like the standard label; one decision for path, operation and switch | User |
| 2026-10-30 | D21: `RECONCILE` visits the tenants of the folders in the context store (one folder for each released Dataset with an NGSI-LD Data storage, D11) and lists the subscriptions of each tenant. Subscriptions of a Dataset that is not released stay as they are and send nothing (D22); RECONCILE checks them after the next release. Rejected: a list of tenants from Scorpio (no API); a list of Datasets from portal-backend (new endpoint) | No new interface; the folders are exactly the Datasets whose subscriptions can be active | Developer |
| 2026-10-30 | D22: the platform deletes subscriptions, it never pauses them. Unrelease does nothing to the subscriptions: the route and the Pipelines are stopped, so no data changes and no notification is sent. PROVISION deletes all subscriptions of a Dataset whose APIs have "Enable subscriptions" off. RECONCILE deletes these too, and also the subscriptions of an owner who lost `DATASET_PAYLOAD_READ` (a known loss only) and anonymous ones after the end of open data or after expiry. Subscriptions with `timeInterval` are rejected (400), because they notify without a change. Rejected: pause with a platform marker and resume (marker in `receiverInfo`, hidden from clients; resume logic in RECONCILE; more code for a state that the owner can restore with one request) | Less state and code; the same protection: no notification without Permission | User |
| 2026-10-30 | D23: a write without a type in the body is checked against the entity type whose request context defines each attribute; the gateway does not read the stored entity. The default `@context` is added only for a Dataset with one entity type | No extra broker request for each write; the check stays a closed world over the types of the Dataset | User |
| 2026-11-05 | Deleting an entity, alone or in a batch, deletes its history; deleting an attribute, also by a merge patch to `urn:ngsi-ld:null`, deletes its values from the history (Scorpio patch 0006). API and Pipeline behave the same; the Temporal API answers 404 for a deleted entity. Rejected: the `deletedAt` marks of NGSI-LD, which keep the values | Erasure requests; a deleted entity is gone with its history, as a deleted FROST Thing | User |
| 2026-11-09 | D24: a Dataset has at most one NGSI-LD API, like OWS and STA; the portal offers no second one, and the backend rejects it (400). The subscriptions belong to that API: PROVISION and RECONCILE also delete the subscriptions whose target its allowlist no longer allows, and those made through an API with another slug (the slug in `jsonldContext`). The release also deletes every subscription of the platform when the slug differs from the slug of the last release, which the portal stores. Switches and allowlist still change only in DRAFT. RECONCILE keeps the context folder of a Dataset while a saga of it runs. RECONCILE keeps its own copy of the scope rules, which the tests check against the same cases as the policy, and its list of Datasets from the folders | One API keeps the rules for a subscription unambiguous | User |
| 2026-11-11 | Scorpio runs with one replica. With two, the replicas share the entity changes through one Kafka consumer group, and the history of Scorpio keeps only the changes that a hash assigns to the replica; most changes get no history. The subscription sync runs through the same consumer group. Several replicas: work item #2661. Rejected: a patch that drops the hash split (the order of the changes of one entity across replicas stays open) | The history is complete only with one writer | User |
| 2026-11-11 | A client that pages through entities with `limit` and `offset` sorts with `orderBy=id`. Without `orderBy`, Scorpio sorts by the creation time only, which the entities of one batch write share, so pages repeat some entities and miss others. Rejected: a broker patch that adds the ID to the default order (every query without `orderBy` gets slower; a client can sort itself) | No broker patch where a client can reach the same result | User |
| 2026-11-17 | D25: a new Data structure version or another entity type of a released NGSI-LD Data storage needs `confirmDataLoss`, like a changed Data structure of a FROST Data storage (409 without it). The next release deletes the subscriptions of the platform whose `jsonldContext` names a context that the release does not write. Only `PROVISION` does this; `RECONCILE` stays as it is. Rejected: delete in `RECONCILE` (notifications with a context that answers 404 until the next run; a new listing of the documents of each folder); only a confirmation (the subscriptions stay broken); block the change while subscriptions exist (the portal knows no subscriptions; the owner may not delete foreign ones) | The broker cannot change the context of a subscription, and the old context answers 404 after the release | User |

---
<!-- The sections below are written by later phases. Leave the headings. -->

## 11. Design

Input: the concept interview of 2026-10-14, the decisions of section 10, code of
`feat/ngsi-ld` and `develop`, valid ADRs. 11.10 designs #2549, the `@context`
and the Data storage nodes; 11.11 designs the context backend.

### 11.0 Architecture decision

The broker separates the Datasets: each Dataset is one tenant of Scorpio, and
each tenant is one PostgreSQL schema in the one database of the broker (D18,
patch 0002). The gateway decides the Permission like for STA and OWS (D10 (1)).
The owner rules of subscriptions, which the path cannot show, are decided by
OPA on facts from the guard plugin (D10 (2)). This follows ADR 023 (APISIX is
the PEP, OPA the PDP) and ADR 032 (authorization logic in OPA, OPA decision
log). Input validation of the NGSI-LD content is no authorization: the plugin
does it, as a backend checks a request body.

One conflict stays:

- ADR 044 rejects body parsing and custom plugin work at the gateway for
  authorization rules. Its reason does not apply here: there, the rule needs
  saved state that only the backend has, and an own backend can check it.
  Scorpio is a third-party backend without authorization, the gateway is the
  only enforcement point, and the decision needs only the request.

The Architecture board approved this exception on 2026-10-22 (Q9). Content:

- The APISIX plugin `ngsi-ld-guard` (Lua) runs on every NGSI-LD route after
  `openid-connect` and `opa`. The `opa` plugin decides the Permission and the
  switches (path, method, route labels), as on every Dataset route. The guard
  plugin then:
  - sets `NGSILD-Tenant` to the Dataset ID of the route, on the proxied request
    and on its own broker calls;
  - parses, decodes and normalizes the request, and rejects malformed input
    (path characters, size limits, keys that are not compact, values that are
    not valid against the validation schemas C4);
  - validates the content against the configuration C3 (entity types,
    declared and required attributes, own contexts, notification target and
    allowlist) and answers 400 or 403 itself (11.4);
  - for subscription requests only, sends the facts of the subscription to the
    OPA policy `civitas/ngsild/decision` (C11) and enforces the decision;
  - does the rewrites (`@context`, `Link`, subscription ID).
- OPA decides only authorization: the Permission (first call) and the owner
  rules of subscriptions (second call).
- The OPA input holds facts only, never attribute values or query values. The
  OPA decision log records every decision (ADR 032); `mask.rego` masks the
  owner part of subscription IDs. The plugin logs only technical errors, as
  JSON (ADR 034).
- Fail closed: OPA not reachable → 503.
- The plugin configuration comes only from the config adapter (saga) through
  the route. The exception applies only to NGSI-LD routes.
- Rejected alternatives: one shared tenant with the Dataset in every ID (D18);
  one database for each tenant (D18); an own backend service before Scorpio
  (variant "full": more state, attack surface and code); the plugin decides
  the owner rules itself; validation and the allowlist match in Rego (no
  authorization, and a URL parser in Rego); the raw body to OPA (APISIX does
  not send the body to OPA, ADR 044 rejects body forwarding, and Rego would
  have to parse JSON-LD).
- Consequences: custom Lua code in the gateway parses and validates the
  NGSI-LD content and gives OPA the facts of the owner rules. A parser that
  reads a request differently from Scorpio validates the wrong content or gives
  OPA wrong facts. The separation of the Datasets
  does not depend on the parser: the tenant header is set for every request.
  Scorpio is patched (0001 to 0004); every update of Scorpio must check the
  patches again. Required: an allowed and a blocked Rego test for every rule;
  parser tests in Lua with the attack list (11.8); a CI job for both;
  NetworkPolicy so that only APISIX, NiFi and the config adapter reach Scorpio;
  review by the security architect.

### 11.1 Affected components

| Area | Component | Change |
|---|---|---|
| scorpio | **new** image build `scorpio/` (civitas-core-platform) | Scorpio 6.0.1 from the pinned source with the patches 0001 (Q23), 0002 (one schema for each tenant, D18), 0003 (contexts of tenant subscriptions), 0004 (subscription sync off the event loop), 0005 and 0006 (history in order, deleted with its entity) , 0007 (delete of a `datasetId` instance) and 0008 (Netty with security fixes); a test of the built image (`scorpio/test/`); distroless, non-root; tests of the patches run in the build (Q22, S1) |
| helm | new component `scorpio` (civitas-core-deployment) | Helm chart: the platform image, all-in-one with Kafka, one replica, `SCORPIO_TENANT_ISOLATION=schema`, one database from the platform or the Operator with a user that owns it, Kafka (SASL/SCRAM postponed, Q10) with an installation prefix for topics, history switch, NetworkPolicy (ingress only from APISIX, NiFi, config adapter; egress to the database, Kafka, the context backend and the internet for notifications, no private or cluster ranges) |
| helm | `apisix` | Install the guard plugin from the plugin image of the platform (init container, emptyDir, Lua path; Q22), add it to the plugin list |
| helm | `config-adapters` | Values: broker URL, history switch, reconcile interval, maximum lifetime of anonymous subscriptions, context backend |
| apisix | **new** plugin `ngsi-ld-guard` (Lua, `apisix-plugins/ngsi-ld-guard`) | PEP and input validation (D10): sets the tenant header, parses, normalizes and validates (11.4), asks OPA (`civitas/ngsild/decision`, C11) for the owner rules of subscriptions, serves and rewrites the context URLs, logs only technical errors (ADR 034) |
| config-adapter | `config-adapter-apisix` | Upstream of an NGSI-LD route is Scorpio. Adds the guard plugin with its configuration (C3) and the switch labels (C14) to the route body; keeps them on update and restore. Refuses an NGSI-LD route without the guard. Reuse from `feat/ngsi-ld`: `RouteUpstreamKind`, `RouteUpstreams`, `PathRewrite`, route label |
| config-adapter | `config-adapter-ngsild` | Lean handler: PROVISION, PRUNE, REMOVE_CONTEXTS, UNPROVISION, RECONCILE (C5). Every broker call carries the tenant header of the Dataset. Context store client (C12) |
| config-adapter | `config-adapter-api` | Entity ID rule (C1), subscription ID (C2), generator of validation schemas from a Data structure version (C4). Reuse: `NgsiLdSchema`, `ApiStandard.NGSI_LD` |
| config-adapter | `config-adapter-nifi` | NGSI-LD sink stage passes the Dataset ID (tenant) and the internal context URL to the processor |
| config-adapter | `config-adapter-flowable` | Steps in create, unrelease and delete workflows; timer workflow for RECONCILE |
| nifi-extensions | `nifi-ngsild-processors` | `PutNgsiLdEntity`: property Dataset ID, sent as the tenant header; ID rule C1; `objectType` of links (AC-60); validation against C4 |
| portal-model | enums | `DataSinkType.NGSI_LD`, `ApiStandard.NGSI_LD`, `PermissionName.DATASET_SUBSCRIPTION_MANAGE`, `RoleDefault` (Data Steward, Data Owner) |
| portal-backend | sinks, named APIs, contexts | NGSI-LD sink configuration; named API standard with the switches and the allowlist (R-49); `@context` builder and documents in the release payload (C13); context links |
| model-forge | runtime schemas | NGSI-LD sink in `datasink.schema.json`; no connector |
| authz | provider `frost_server`, OPA data, package `civitas/ngsild` | NGSI-LD path mapping with `temporal` (READ) and the switch labels (C14); the package `civitas/ngsild` decides the owner rules of subscriptions (C11) and evaluates the manager Permission. `mask.rego` masks the owner part of subscription IDs |
| portal-frontend | Data storage panel, API page | NGSI-LD panel and API configuration page with the switches and the allowlist field; context links |
| authz-repository | user context, Dataset state | No change; RECONCILE reads them |
| dev-environment | ngsi-ld, apisix | Scorpio from `scorpio/` in schema mode with the user `scorpio` (owner of the database `ngb`); context backend; APISIX mounts the plugin |

### 11.2 Contracts

All contracts are new. Our components are released together, so no backward
compatibility between them is needed. The public NGSI-LD API follows
GS CIM 009 V1.9.1 with the deviations D-a to D-h.

| # | Contract | Content | Consumers |
|---|---|---|---|
| C1 | Entity ID | Any absolute URI (with a scheme, RFC 3986). The Pipeline keeps a value that is a URN and makes `urn:ngsi-ld:<entityType>:<localId>` from any other value without whitespace and without `/ ? # % [ ]` (others are rejected); Relationship objects the same with the target type of `ref<Type>`. A client sends the complete ID. The ID is unique only in the tenant of the Dataset | Clients, NiFi, adapter |
| C2 | Subscription ID | `urn:ngsi-ld:Subscription:<owner>:<localId>`; `<owner>` = `sub` of the token, or `anonymous`. The plugin sets it; a client ID with another owner is rejected | Clients, plugin, OPA, adapter |
| C3 | Guard plugin configuration (on each NGSI-LD route) and plugin metadata (once for the gateway) | Route: `dataset_id` (the tenant); `context_public_base`, `context_internal_base` (`<read base>/<datasetId>`); `entity_types[]` with `type`, `context_url` (internal form), `attributes`, `value_schemas`, `required`; for each slug the `notification_allowlist`. Metadata: `broker_url`, `opa_url`, `history_enabled`, `anonymous_max_lifetime_seconds` (required), `opa_policy` (`civitas/ngsild/decision`), `max_body_bytes`, `max_batch_entities`, `max_response_bytes`, `timeout_ms`. Both schemas reject unknown and missing keys; without metadata the plugin answers 503. The route's `proxy-rewrite` also sets `NGSILD-Tenant`. The plugin sends `dataset_id` and `anonymous_max_lifetime_seconds` in the OPA input (C11) | Route: config adapter (writes); metadata: deployment (writes); plugin (reads); OPA (in the input) |
| C4 | Validation schemas | JSON Schema 2020-12 (ADR 045, 048), one per entity type and payload form (normalized, concise, keyValues for writes where the standard allows it; partial forms for PATCH). Generated by the config adapter from the inlined Data structure version and the NGSI-LD attribute types | plugin, NiFi processor |
| C5 | Saga commands, adapter `ngsild` (when NGSI-LD is switched off, the orchestrator skips the NGSI-LD steps of unrelease and delete with a warning, AC-45; a handler that failed to start fails these steps) | Every broker call with `NGSILD-Tenant: <datasetId>`. PROVISION (check the broker, write the context folder, delete the subscriptions of the tenant when the API has "Enable subscriptions" off, else those whose target the allowlist no longer allows and those made through an API with another slug, and all subscriptions of the platform when the slug differs from the last release; returns the released slug); PRUNE (create saga after PROVISION, only with an NGSI-LD Data storage: delete the entities and history of types that are no longer in the Data storages); REMOVE_CONTEXTS (unrelease, after a wait of 65 s for running writes, AC-57: delete the context folder; skipped after a failed earlier step); UNPROVISION (delete the subscriptions, entities and history of the tenant, in pages, idempotent; then the folder). PRUNE and UNPROVISION repeat the read and delete until a read finds nothing more to delete, at most 10 times: Scorpio keeps no stable page order when timestamps are equal; RECONCILE (flow 4) | Flowable orchestrator |
| C6 | NiFi processor `PutNgsiLdEntity` | Property Dataset ID (required, UUID) → header `NGSILD-Tenant`; property Context URL (internal form); property Linked Contexts (internal form of the other entity types of the Dataset, for `objectType`, AC-60); failure relationship with the cause for invalid entities | config adapter NiFi stage |
| C7 | Helm values | `ngsild.enabled` (false), `ngsild.history.enabled` (true), `ngsild.database.*` (required when enabled), `ngsild.subscriptions.anonymousMaxLifetime` (1h), `ngsild.subscriptions.reconcileInterval` (1m, interim until Q17), Kafka topic prefix. The chart sets `SCORPIO_TENANT_ISOLATION=schema` | Operator |
| C8 | Public API path | `https://api.<domain>/v1/datasets/{datasetId}/{slug}/ngsi-ld/v1/…` (ADR 039, 040) | Clients |
| C11 | OPA input and result of `civitas/ngsild/decision` (subscription requests only) | Input: `request` (method, path, `X-Userinfo`) and `ngsild` with `config` (`dataset_id`, `anonymous_max_lifetime_seconds`) and the facts of the subscription request: `kind` and `subscription` (`path_id`, `id`, `now` and the other facts the owner rules read). For `GET /subscriptions`: `response.subscription_ids`. Result: `allow`, `reason`; for a new anonymous subscription the `expiresAt` maximum; for a list the visible IDs. Never attribute values or query values | plugin (sends), authz (decides) |
| C14 | Route labels of an NGSI-LD route | `civitas-named-api-standard: NGSI_LD`; `civitas-ngsild-writes-enabled` and `civitas-ngsild-subscriptions-enabled` (`"true"` or `"false"`, missing = `"false"`) from the named API. `providers/frost_server.rego` reads them (D20) | config adapter (writes), OPA (`civitas/authz`) |
| C15 | Scorpio tenant (schema mode, patch 0002) | Header `NGSILD-Tenant: <datasetId>`. Schema `ngb_<first 16 bytes of SHA-256 of the tenant, hex>` in the database of the broker, created with the migrations of Scorpio on the first access; the table `tenant` in `public` maps the tenant to the schema. A schema without all tables and functions of `public` is not used | gateway, adapter, NiFi (send), Scorpio |

### 11.3 Data and migration

- **Broker data:** entities, history and subscriptions of each Dataset in its
  own schema of the one database (C15). The default tenant (`public`) holds no
  Dataset data; it holds the stored `@context` documents of Scorpio and the
  table `tenant`. The platform creates no database and no table there; Scorpio
  creates the schemas.
- **Platform data:** NGSI-LD sink configuration (Data structure, entity type)
  in the existing sink storage of portal-backend; the switches and the
  allowlist on the named API (migrations `V1_2_32` to `V1_2_34`). An NGSI-LD
  Data storage can be the target of several Pipelines (E10). The guard plugin
  configuration lives in the APISIX route (etcd) and is rebuilt from the saga
  on every update.
- **Upgrade:** new feature. Installations with `ngsild.enabled=false` do not
  change. No migration of existing data. Switching the history on later
  records from that time on.
- **Deletion:** UNPROVISION empties the tenant; the empty schema stays (section 8).
- **Backup:** the Operator backs up the broker database. APISIX routes can be
  rebuilt from the platform.

### 11.4 Rules

| Request | Rule | Where |
|---|---|---|
| Every request | Permission from the Dataset ID in the path and the operation; anonymous only on open data for reads (and the subscription create, H-2) | `opa` plugin, `civitas/authz` (`frost_server.rego`, `data.json`) |
| Every write of the Core API | 403 (401 without credentials) when the label `civitas-ngsild-writes-enabled` is not `"true"` (AC-50, AC-51) | `civitas/authz` (D20) |
| Subscription create and change | 403 (401 without credentials) when the label `civitas-ngsild-subscriptions-enabled` is not `"true"` (AC-55, AC-56) | `civitas/authz` (D20) |
| Every request to the broker | Set `NGSILD-Tenant` to the Dataset ID; remove credential headers; work only on the normalized path; reject `;`, `%`, `\` in the path and bodies above the limit | plugin |
| Writes (entity, batch, attrs) | Keys compact and known; values valid against C4; entity type of the Dataset; attributes declared; required attributes on create and replace; only own contexts or the core context; for `/attrs` the request context gives the type (D23). A violation → 400; a batch with one violation is rejected as a whole | plugin (input validation) |
| Write without `@context` | The plugin adds the context of the entity type (E4, AC-43) | plugin |
| `/temporal/**` with history off | 503 with an NGSI-LD problem detail | plugin (plugin metadata `history_enabled`) |
| `POST /subscriptions`, `PATCH /subscriptions/{id}` | Create: the plugin sets the ID (C2) and, without a `jsonldContext`, the public context URL (Q23). Change: only `description`, `isActive`, `expiresAt`, `watchedAttributes` and `notification` change (an unchanged `id` or `type` may be repeated, any other member → 400); the context stays: the plugin removes `jsonldContext` and `@context` from the body and sends the stored context as `Link`, another context → 400; a stored context that is no context of the Dataset any more (new Data structure version) → 400. Both: the plugin checks the contexts and the form of the target URL (400) and matches the target against the allowlist of the API: scheme, host (a `*` is one or more whole labels), port, path prefix (no match → 403); `timeInterval` → 400 (D22). OPA: owner of the new ID; anonymous: only create, `expiresAt` ≤ maximum | plugin, `civitas/ngsild` |
| `GET/PATCH/DELETE /subscriptions/{id}` | owner = `sub` of the token, or manager (`DATASET_SUBSCRIPTION_MANAGE`), else 404; `isActive` is the choice of the client (D22) | `civitas/ngsild`, plugin |
| `GET /subscriptions` | The plugin reads the pages of the tenant; OPA keeps the visible IDs (own, or all for the manager); the plugin paginates | plugin, `civitas/ngsild` |
| `GET …/jsonldContexts/{id}` | READ on the Dataset; the ID must be a context ID of C3, else 404; the plugin serves the document from the context backend (D1, D16) | `civitas/authz`, plugin |
| Context URLs | Client `Link` and `@context`: public form of an own context → internal form; responses: internal → public form; never other strings (D8) | plugin |
| Blocked | `/csourceRegistrations`, `/entityMap`, `/jsonldContexts` (except `GET /jsonldContexts/{id}`), `/csourceSubscriptions` → 403 (anonymous 401) | `civitas/authz` and plugin |

Queries, `idPattern`, `join`, `/types` and `/attributes` go to the broker
unchanged: the tenant limits them to the Dataset.

### 11.5 Flow

```mermaid
flowchart LR
    C[Client] --> AX["APISIX route per API<br/>openid-connect, opa"]
    AX -->|"Dataset + operation + switch labels"| OPA[OPA]
    AX --> G["ngsi-ld-guard<br/>tenant header, rules 11.4"]
    G -->|"subscriptions: owner facts (C11)"| OPA
    G -->|"NGSILD-Tenant: Dataset"| S[("Scorpio<br/>one tenant per Dataset")]
    S --> DB[("PostgreSQL<br/>one schema per tenant")]
    S <--> K[Kafka]
    S -->|"notifications<br/>egress policy"| T[Allowlisted target]
    S -->|"@context"| CB[Context backend]
    G -->|"@context"| CB
    P["Pipeline: PutNgsiLdEntity<br/>tenant header, validation"] --> S
    CA["Config adapter"] -. "route, labels, plugin config (C3)" .-> AX
    CA -. "PROVISION / PRUNE / UNPROVISION / RECONCILE" .-> S
    CA -. "documents" .-> CB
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
    C->>A: POST /entityOperations/upsert [E1, E2]
    A->>A: token valid; OPA: CREATE and UPDATE on Dataset P, writes switched on
    A->>G: request
    G->>G: parse; validate E1, E2 against C3 and C4 (violation → 400)
    G->>S: upsert [E1, E2], NGSILD-Tenant: P
    S-->>C: result
```

Subscription with owner (flow 2): the plugin sets the ID with the `sub` of the
token and the `jsonldContext`, and matches the target against the allowlist;
OPA checks the owner rules and the expiry; the plugin forwards the request with the tenant
header. Notifications go from Scorpio directly to the target, with the
`jsonldContext` as the context URL (Q23).

Lifecycle (flow 3): release calls PROVISION (and PRUNE) before the route;
unrelease removes the route (API gone), waits 65 s for running writes (APISIX
default timeout 60 s, AC-57) and calls REMOVE_CONTEXTS; the
subscriptions stay and send nothing, because nothing changes (D22); deleting the
Dataset calls UNPROVISION.

RECONCILE (flow 4):

```mermaid
sequenceDiagram
    participant F as Flowable timer
    participant N as Adapter ngsild
    participant B as Context backend
    participant S as Scorpio
    participant R as authz-repository
    F->>N: RECONCILE (every reconcileInterval)
    N->>B: list the folders (released Datasets, D21)
    loop each Dataset folder
        N->>R: state of the Dataset (open data, subscriptions enabled, allowlist, slug)
        N->>S: list subscriptions (NGSILD-Tenant: Dataset)
        loop each subscription
            N->>N: owner from the ID (C2)
            alt anonymous and open data ended, or expired
                N->>S: delete
            else no API with "Enable subscriptions"
                N->>S: delete
            else target not in the allowlist, or made through another API (slug)
                N->>S: delete
            else owner has no DATASET_PAYLOAD_READ
                N->>R: user context of owner
                N->>S: delete
            end
        end
    end
    N->>B: delete folders of Datasets that are not released and have no saga running (D14, D17)
```

### 11.6 Architecture check

| ADR / principle | How the design follows it |
|---|---|
| ADR 014 API management | All access through APISIX ✅ |
| ADR 023, 032 authorization | ✅ The Permission comes from `civitas/authz` like for STA and OWS; the owner rules of subscriptions are decided in `civitas/ngsild`; decisions in the OPA decision log (D10). Input validation is no authorization and stays in the plugin |
| ADR 044 authorization | **Deviation, approved** 2026-10-22, see 11.0 (Q9): the gateway plugin parses the body of subscription requests and gives the owner facts to OPA |
| ADR 031 orchestrated saga | Adapters only execute commands; the timer workflow is in the orchestrator ✅ |
| ADR 038 platform scope | NGSI-LD broker is in scope; the database may come from the Operator ✅ |
| ADR 039, 040 Dataset API | Path and standard enum `NGSI_LD` ✅ |
| ADR 043 Kafka SASL/SCRAM | **Deviation**, postponed (Q10): Scorpio uses the plain internal listener of the other components until civitas-core-deployment#333 |
| ADR 024 Linkerd | Scorpio in the mesh; notifications leave the mesh to the internet through the egress policy |
| ADR 034 logging | Plugin logs technical errors as JSON, without `sub` and query values, never payloads; decisions in the OPA decision log |
| ADR 045, 048 JSON Schema 2020-12 | Validation schemas ✅ |
| ADR 047 NiFi, ADR 052 Model Forge | Pipelines write; schemas are pulled through the saga ✅ |
| ADR 012 deployment | Helm chart in the Helmfile ✅ |
| Container image guidelines | Scorpio image built, hardened and scanned by the platform (Q22) ✅ |
| Principle 7 standard before custom | Tension: the plugin is custom code that parses input, and Scorpio is patched (three small patches with tests) → part of the ADR exception; the rules are in Rego |
| Principle 9 consistency | The Permission path is the same as for STA and OWS ✅. Tension: Lua is new → part of the ADR; plugin kept small |
| Principle 10 multi-tenancy, AR-1 | ✅ Each Dataset is a tenant of the broker with its own schema; the gateway sets the tenant, a client cannot choose it |

### 11.7 Threat check

| Entry point or flow | Who reaches it | Attacker gains | Control |
|---|---|---|---|
| NGSI-LD API (all operations) | Internet, anonymous for open data | Data of other Datasets | OIDC, OPA Permission on the Dataset of the path; the plugin sets the tenant of the route on every request; the broker keeps each Dataset in its own schema (W-1, W-3, AR-16) |
| `NGSILD-Tenant` header | Internet | Data of another tenant, new schemas | The `proxy-rewrite` of the route and the plugin overwrite the header with the Dataset of the route, so the tenant holds also when APISIX does not run the plugin; an NGSI-LD route without the plugin is never written (W-12) |
| Encoded or unusual paths and IDs | Internet | Bypass of the path rules | Decide only on the normalized and decoded path; reject `;` path parameters; the tenant does not depend on the path text (W-12) |
| JSON-LD keys and `@context` | Internet | Hidden members, foreign terms, loading of foreign URLs | Only compact known keys; only own contexts (W-12, W-15, W-16) |
| Subscriptions | Logged-in and anonymous clients | SSRF, foreign subscriptions, flood | Allowlist of the API (no internal hosts in entries), egress NetworkPolicy, owner in the ID set by the plugin, maximum lifetime for anonymous (W-16, AR-14) |
| Scorpio port inside the cluster | Pods | Bypass of the gateway, any tenant | NetworkPolicy: only APISIX, NiFi, config adapter (AR-16) |
| Tenant schema | Fault, Operator objects in `public` | Reads of the default tenant through the `search_path` | Patch 0002 uses a tenant schema only when it has all objects of `public` (fail closed); `public` holds no Dataset data |
| Scorpio patches | Update of Scorpio | A patch no longer fits, behaviour changes | `git apply` fails the build; tests of the patches run in the build; check the patches at every update |
| Plugin → OPA decision (C11) | Plugin only | Wrong owner facts, when the parser reads a subscription request differently from Scorpio | Same token as the request; internal network; parser tests with the attack list; fail closed (503) |
| Adapter → authz-repository, Scorpio, context backend | Adapter only | — | Internal network, service accounts, Basic Auth for the write listener |
| Large bodies and batches | Internet | Memory exhaustion in APISIX | Body size limit, batch size limit (W-13) |
| Decisions | — | Missing audit | OPA decision log of every decision, input without values, owner part masked (L-2, ADR 032) |

TR-03187 level 1: W-1, W-3, W-12, W-13, W-15, W-16, W-20, AR-14, AR-16,
L-2, CT-1 to CT-5 (Scorpio image and chart). Review by the security
architect is required (new plugin mechanism, authorization change, separation
of Datasets, patches of a third-party component).

### 11.8 Test approach

| AC | Level | Note |
|---|---|---|
| AC-1, AC-2 | Helm template tests, manual UAT; Scorpio: two tenants in one database, user without `CREATEDB` | Default values; database only from values |
| AC-3, AC-4 | Integration (portal-backend), Bruno `dataset-saga-ngsild` (AC-3) | |
| AC-5, AC-6 | Unit (processor: tenant header, ID rule C1), integration (NiFi in dev environment) | |
| AC-7 to AC-13, AC-39 to AC-41 | Unit (Rego: `frost_server` mapping; Lua: tenant header set and overwritten, parser, OPA call and fail closed), integration (APISIX + Scorpio in the CI API test stack, two Datasets), E2E | Isolation of two Datasets in the Bruno folder `dataset-saga-ngsild` |
| AC-14 to AC-20, AC-43, AC-50, AC-51 | Unit (Rego: validation rules, switch labels; Lua: parser, values against C4, checks against the types of the request context for `/attrs`; schema generator in Java), integration, E2E | Allowed and blocked for each Payload Permission and each switch |
| AC-21 to AC-23 | Integration, E2E | History on and off |
| AC-24 to AC-32, AC-44, AC-55, AC-56 | Unit (Rego: owner, manager, allowlist, lifetime, switch label; Lua: subscription ID), integration, Bruno `dataset-saga-ngsild` (all but AC-56: its release with the switch off has unit tests) | Manager allowed and blocked; anonymous allowed and blocked |
| AC-33 to AC-38, AC-45, AC-57 | Unit (adapter: tenant header on every call, RECONCILE over the folders), integration (saga), E2E, manual UAT | RECONCILE with a short interval in tests |
| Patches 0001 to 0004 | Unit tests in the image build (`Civitas*Test`); E2E against PostgreSQL: two tenants, restart with a tenant subscription, first read of a new tenant, fail closed | |

Security tests: the attack list of the verify report of the full variant
(encoded paths, key forms, loopback targets) as automated regression tests
for the plugin.

### 11.9 Merge plan

| Order | Work item | Changes | `develop` after the merge |
|---|---|---|---|
| 1 | civitas-core-deployment#397 | Helm: Scorpio from the platform image, tenant isolation, database owner, APISIX plugin mount, context backend, values C7 | NGSI-LD off; nothing visible |
| 2 | #2542 to #2548 | One MR from `feat/ngsi-ld-schema-per-tenant`: Scorpio image build, context, Data storage and sink, named API with plugin and OPA, writes, history, subscriptions, lifecycle | NGSI-LD works when the Operator switches it on |
| 3 | #2549 | Own MR after 2 | Pipeline writes get `observedAt` |

The work items depend on each other (one plugin, one policy, one adapter), so
they go into one MR. NGSI-LD is off by default, so `develop` stays usable. The
images of the platform (Scorpio, guard plugin) must be published before
civitas-core-deployment#397 can use them.

### 11.10 `@context`, IRIs, `observedAt` and Data storage nodes

Input: D1 to D9 (Decision log).

**Scope.**

- **#2549:** the Pipeline sink sets `observedAt` from `dateObserved` (AC-47, AC-48).
- **#2542:** the `@context` of an entity type has the access rules of the
  Dataset (AC-3); the namespace of the terms does not depend on the version or
  on the API domain (D2).
- **#2543:** several NGSI-LD Data storage nodes of one Dataset may have the
  same entity type, and they must use the same Data structure version (D5, D6).

#### Affected components

| Area | Component | Change |
|---|---|---|
| portal-backend | `NgsiLdContextService` | Namespace of the terms = logical Data structure URN (the versioned URN without the version part) + `#`, no API base URL (D2). One document for each entity type (D8, D9). Context links of a named API point to the `jsonldContexts` path of this named API (D1) |
| portal-backend | `DataSinkService` | All NGSI-LD Data storages of one Dataset with the same entity type use the same Data structure version (D6); otherwise 409 with a clear message |
| portal-frontend | NGSI-LD panel, named API page | Shows the error of D6. Shows the context links of the named API |
| apisix | `ngsi-ld-guard` | Answers `GET …/jsonldContexts/{id}` (D1, D16). Accepts and rewrites context URLs only in `@context` members and `Link` header values, never in other strings |
| authz | OPA data, Rego tests | `GET jsonldContexts/{id}` on an NGSI-LD route maps to READ (open data: anonymous allowed). `GET jsonldContexts` (list), POST and DELETE stay denied |
| config-adapter | `config-adapter-apisix` (C3) | Context URLs for each entity type in the internal form; the plugin builds the public form from the route itself |
| config-adapter | `config-adapter-nifi` (`NgsiLdSinkStage`) | Sets `Observed At Field` = `dateObserved` only when the Data structure version has `dateObserved` as String with format `date-time` (D3) |
| nifi-extensions | `PutNgsiLdEntity`, `EntityMapper` | `Observed At Field`: the field stays an attribute; its value is converted to UTC for `observedAt`; `observedAt` on every attribute of the record (D3). Ready NGSI-LD entities (AC-58) keep their own `observedAt` (D4) |
| helm, dev-environment | APISIX routes | Deny route `/v1/contexts/*` (404, no upstream) with a priority above the portal-backend route `/v1/*` (D7) |

#### Contracts

| # | Contract | Content |
|---|---|---|
| C3 | Guard plugin configuration | The context URL of each entity type is given in the internal form. The plugin accepts a context URL from a client when it is the internal form or the public form of a context ID of the Dataset below **any** named NGSI-LD API of the same Dataset (pattern: `<api base>/v1/datasets/<own Dataset>/<any slug>/ngsi-ld/v1/jsonldContexts/<URN>:<own entity type>`, D8). In responses it writes the public form of its own route |
| C6 | NiFi `PutNgsiLdEntity`, property `Observed At Field` | The field stays an attribute; its value must be a date-time (shared format rules, `t/format-cases.json`); `observedAt` = the value in UTC. Unset: no `observedAt` |
| C8 | Public API path | `GET https://api.<domain>/v1/datasets/{datasetId}/{slug}/ngsi-ld/v1/jsonldContexts/{id}` ("Serve @context", GS CIM 009). `{id}` = `<Data structure version URN>:<entity type>` of an entity type of the Dataset (D8). Other IDs: 404. Response `application/ld+json`, `Cache-Control: private` |
| C9 | Term IRIs | `<logical Data structure URN>#<term>` for the entity type and each attribute of the Data structure; each is an explicit term (D8). Exception (D9): a name that the core context defines keeps its core IRI and gets no own term; member names of NGSI-LD are no attributes, and an entity type is never a core term. No own `@vocab`: the core context comes last and its `@vocab` wins. Stable across versions and API domains. The same Data structure in two Datasets gives the same IRIs |

#### Data and migration

- No new table and no new column for D5 and D6.
- NGSI-LD is not released, so there is no migration of term IRIs.

#### Flow

```mermaid
sequenceDiagram
    participant C as Client
    participant A as APISIX (oidc, opa)
    participant G as ngsi-ld-guard
    participant B as Context backend (read listener)
    participant S as Scorpio
    C->>A: GET …/ngsi-ld/v1/jsonldContexts/{id}
    A->>A: OPA: READ on the Dataset (anonymous only for open data)
    A->>G: request
    G->>G: ID is a context ID of this Dataset? else 404
    G->>B: GET /<datasetId>/{id}
    B-->>G: @context
    G-->>C: 200 application/ld+json, private
    Note over C,S: Writes and queries: the client sends the public URL;<br/>the plugin rewrites only @context and Link to the internal URL;<br/>Scorpio loads it from the context backend.
    C->>A: GET /v1/contexts/{id}
    A-->>C: 404 (deny route)
```

#### Architecture check

| ADR / principle | How it follows |
|---|---|
| ADR 023, 032, 044 | OPA decides READ for the context path. The plugin answers 404 for an ID that is no context of C3 (input validation) |
| ADR 039, 040 Dataset API | The context is part of the named API path ✅ |
| ADR 014 API management | Public access only through APISIX ✅ |
| Principle 7 standard before custom | Standard endpoint `jsonldContexts/{id}` instead of an own path ✅ |

#### Threat check

| Entry point or flow | Who reaches it | Attacker gains | Control |
|---|---|---|---|
| `GET …/jsonldContexts/{id}` | Internet; anonymous for open data | The model of a Dataset without read access | OIDC, OPA READ on the Dataset; the ID must be an entity type of the Dataset, else 404 (W-1, W-3) |
| Path `/v1/contexts/*` through APISIX | Internet, logged-in users | Published models | Deny route with higher priority; automated test with and without login (W-1, AR-16) |
| Context URL rewrite | Internet | SSRF through a rewritten notification URL | Rewrite only in `@context` members and `Link` values (W-12, W-16) |
| `dateObserved` from a source | Data source | Wrong or invalid `observedAt`, broker 400 for a whole batch | Format check before the write; invalid → that record to failure (W-12) |

TR-03187 level 1: W-1, W-3, W-12, W-16, AR-16.

#### Test approach

| AC / rule | Level | Note |
|---|---|---|
| AC-3 | Unit (plugin: own ID, foreign ID, unknown ID), Rego (allowed and blocked: READ, no READ, anonymous on open and not open data), Bruno `dataset-saga-ngsild` (context through the named API) | |
| AC-4 | Unit (portal-backend: no document for a DRAFT version) | |
| Deny route (D7) | Bruno `dataset-saga-ngsild`, Helm template test | `/v1/contexts/*` 404 with and without login |
| D2 IRIs | Unit (`NgsiLdContextService`), integration | Same IRIs for 1.0 and 1.1 of one Data structure; no API base URL in the document |
| Context rewrite | Unit (plugin) | A notification URL with the public base is not rewritten |
| D6 | Unit and integration (portal-backend), frontend unit | Same type and same version: allowed; same type and other version: 409; two Pipelines with own nodes of one type: allowed |
| AC-47 | Unit (`EntityMapper`, `NgsiLdSinkStage`), Bruno `dataset-saga-ngsild` | `dateObserved` stays; `observedAt` on every attribute; `+02:00` → UTC |
| AC-48 | Unit, Bruno `dataset-saga-ngsild` (no `dateObserved` value) | No `dateObserved` value, no `dateObserved` attribute, `dateObserved` without format `date-time`: no `observedAt`, record stored |
| Invalid `dateObserved` | Unit | Record to failure with the reason; the other records of the batch are written |
| D4 | Unit (`EntityMapper` for ready entities, plugin) | Own `observedAt` kept, not added, not converted |

#### Merge plan

- #2549 needs #2543 and #2546. Its own MR after the main MR. Before #2549,
  Pipeline writes have no `observedAt` (AC-48 behaviour).
- civitas-core-deployment#397 gets the deny route (D7).

### 11.11 Context backend (Q14, D11)

Input: D11 to D17 (Decision log).

#### Affected components

| Area | Component | Change |
|---|---|---|
| helm | new component `context-backend` (civitas-core-deployment) | NGINX from a pinned upstream image without root (D15), configuration from a ConfigMap. One replica, PVC (ReadWriteOnce) for the documents, emptyDir for temporary files, `readOnlyRootFilesystem`. Read listener and write listener (C12). Basic Auth for the write listener from a generated Secret. NetworkPolicy (C12). On only when NGSI-LD is on |
| helm | `scorpio`, `nifi`, `apisix`, `config-adapters` | Scorpio egress to the read listener. The context base values point to the read listener. Values for config-adapter-ngsild: write URL and Secret of the context backend. The deny routes `portal-contexts-deny*` (D7) |
| portal-backend | `DataSetSagaPublisher`, `NgsiLdContextService` | The release payload carries the finished `@context` document for each NGSI-LD sink (C13, D12). `contextLinks` (public `previewUrl` links) |
| config-adapter | `config-adapter-ngsild` | Context client (WebDAV over the existing OkHttp client). `PROVISION` writes the folder of the Dataset; `REMOVE_CONTEXTS` and `UNPROVISION` delete it; `RECONCILE` lists the folders, visits their tenants (D21) and deletes the folders of Datasets that are not released (D14), not before the grace period (D17). Internal context URLs contain the Dataset folder |
| config-adapter | `config-adapter-flowable` (`dataset-create.bpmn`) | The NGSI-LD steps `PROVISION` and `PRUNE` come before `CREATE_ROUTE` (D13). Compensation of `PROVISION`: delete the folder |
| config-adapter | `config-adapter-apisix` (C3), `config-adapter-nifi` (sink stage) | The internal context URL contains the Dataset folder: `<read base>/<datasetId>/<URN>:<type>` |
| apisix | `ngsi-ld-guard` | `serve_context` reads the document from the read listener (internal URL of C3). A 404 for an ID that C3 names is a fault of the backend: answer 502 and log an error (D14) |
| dev-environment | `ngsi-ld/docker-compose.yml`, `apps/docker-compose.yml`, `ci/docker-compose.api-test.ngsild.yml` | NGINX context backend with the same configuration; context base values; the Bruno folder `dataset-saga-ngsild` checks the folder after release and unrelease |

#### Contracts

| ID | Contract | Content |
|---|---|---|
| C12 | Context backend | **Read listener** (cluster-internal HTTP): `GET` and `HEAD /<datasetId>/<URN>:<type>` → the document, `Content-Type: application/ld+json`; every other method 405; no directory listing; unknown path 404. Reachable from APISIX, Scorpio and NiFi only. **Write listener** (cluster-internal HTTP, Basic Auth): `PUT` of a document (the folder is created with it), `DELETE /<datasetId>/` (the folder with its documents), `GET /` as a JSON listing of the folders for `RECONCILE`. Reachable from config-adapter-ngsild only. Path segments: Dataset ID as UUID, context ID as `NgsiLdContextId`; the adapter rejects other values before the call |
| C13 | Saga payload of a release (portal-backend → config adapters) | Each NGSI-LD sink carries its context ID and the `@context` document as JSON |
| Helm | `context-backend` values | Image, PVC size and storage class, resources; on with NGSI-LD. Context base values of the config adapters are set by the chart from the service name, not by the Operator |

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
- Upgrade: before the first release with NGSI-LD on, no Dataset has a folder; the release saga
  writes it.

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
    A->>A: OPA: READ on P; plugin: ID is a context of C3
    A->>B: GET /P/<URN>:<type> (read listener)
    B-->>C: @context
    C->>A: POST /entities (Link: public URL)
    A->>S: Link: internal URL, NGSILD-Tenant: P
    S->>B: GET /P/<URN>:<type> (read listener)
    Note over F,B: Unrelease: DELETE_PIPELINES, DELETE_ROUTE, wait 65 s, REMOVE_CONTEXTS → DELETE /P/
    Note over N,B: RECONCILE: GET / → tenants of the folders; folder of a Dataset that is not released and has no saga running → DELETE
```

#### Architecture check

| ADR or principle | How the design follows it |
|---|---|
| Q14 (Architecture board, 2026-10-22) | Component as decided; no own ADR (Q24) |
| ADR 023, 032, 044 | No new decision point. OPA decides the public read; the read listener has no authorization of its own and is reachable only inside the cluster from three components |
| Least privilege, defence in depth | Write access only for config-adapter-ngsild, with credentials and NetworkPolicy; no context endpoint without authentication in portal-backend; the deny route stays |
| Secure defaults | Off with NGSI-LD; no listing on the read listener; methods limited per listener |
| Container image and deployment guidelines | Pinned digest, no root, `readOnlyRootFilesystem`, default-deny NetworkPolicy (D15) |
| One release for all components | C3, C12 and C13 change without compatibility |

#### Threat check

| Entry point or flow | Who can reach it | What an attacker gains | Control |
|---|---|---|---|
| Write listener | config-adapter-ngsild only (NetworkPolicy) | Changed `@context` → wrong term mapping for writes and reads of a Dataset; deleted folder → writes fail | NetworkPolicy, Basic Auth from a generated Secret, only `PUT`, `DELETE` and the listing; path segments checked in the adapter; no TLS inside the cluster, as for the other internal services (TR-03187: secrets not in code, least privilege) |
| Read listener | APISIX, Scorpio, NiFi (NetworkPolicy) | The data model of any released Dataset, also without READ on it | NetworkPolicy; no listing; clients reach documents only through the named API with OPA READ (AC-3); the deny route keeps `/v1/contexts/*` closed |
| Saga payload (C13) | Kafka of the platform | The document is the same content that the inlined model already carries | Existing Kafka controls (Q10 open) |
| Lost or emptied PVC | Operator, fault | Context 502 on the named API, broker writes fail | Plugin logs an error; operator note: unrelease and release |

#### Test approach

| What | Level |
|---|---|
| AC-3, AC-12 | Bruno `dataset-saga-ngsild` against the context backend (AC-3), unit (AC-12) |
| AC-4 | Unit (portal-backend: no document for a DRAFT version in the payload); plugin: ID not in C3 → 404 |
| C12 read listener | Bruno `dataset-saga-ngsild` and Helm policy test: GET allowed; PUT, DELETE and listing blocked |
| C12 write listener | Integration (adapter context client against NGINX in Testcontainers): with credentials allowed, without or with wrong credentials 401; NetworkPolicy test: another pod blocked |
| D13 release order | Unit (BPMN): failed write → release fails, compensation deletes the folder, no route |
| Unrelease, delete | Unit and Bruno `dataset-saga-ngsild`: folder gone after unrelease and after delete |
| D14, D21 RECONCILE | Unit: folder of a Dataset that is not released or unknown → deleted; released → kept, and its tenant visited |
| D17 grace period | Unit: folder of a Dataset that is not released, younger than the grace period → kept; older → deleted; no modification time → kept; setting missing → `PT5M` |
| D14 plugin | Unit: backend 404 for an ID in C3 → 502 and error log |
| C3, NiFi URL | Unit (config adapter): internal URL contains the Dataset folder |

#### Merge plan

- The platform part goes into the main MR. The deployment part (component `context-backend`,
  values, NetworkPolicies) goes into the MR of civitas-core-deployment#397.

## 12. Implementation notes

Branch `feat/ngsi-ld-schema-per-tenant` of civitas-core-platform. All work
items #2542 to #2548 are built together in this branch. Integration test: the
Bruno folder `api/portal-backend/bruno-api/dataset-saga-ngsild` in the CI job
`api-test-backend` (two Datasets).

### Scorpio image (all work items)

| Path | Content |
|---|---|
| `scorpio/Dockerfile` | Build from the pinned source of 6.0.1 (SHA-256 checked), `git apply` of `scorpio/patches/*.patch`, Maven build with the tests `Civitas*Test`; runtime `gcr.io/distroless/java21-debian13:nonroot` pinned by digest |
| `scorpio/patches/0001-keep-jsonldContext-of-subscriptions.patch` | Q23 (`SubscriptionController`, `SubscriptionService`, `SubscriptionTools`, `CivitasJsonldContextTest`) |
| `scorpio/patches/0002-tenant-schema-isolation.patch` | D18, C15 (`ConnectionManager`: one pool for all named tenants without a statement cache, `search_path` set on each use together with a check of the schema and its last migration, statements in autocommit as upstream, except a history batch (patch 0005); schema created and migrated once on the first access, Flyway on a worker thread and only when the schema is behind the default tenant; new `CivitasTenantSchema` with the schema name, the rewrite of `public.` in the migrations for Flyway and the completeness check; `CivitasTenantSchemaTest`) |
| `scorpio/patches/0003-load-subscription-context-of-tenants.patch` | `SubscriptionInfoDAO.loadSubscriptions` reads the context of a tenant subscription from the default tenant |
| `scorpio/patches/0004-blocking-subscription-sync-handlers.patch` | The Kafka handlers of the subscription sync run on a worker thread, so a message during the start does not make the start of the subscription service fail |
| `scorpio/patches/0005-history-in-order.patch` | The history of a tenant is written in the order of its changes, one write run at a time, each batch in one transaction; a failed batch is written again entity by entity |
| `scorpio/patches/0006-delete-removes-history.patch` | Deleting an entity or an attribute deletes its history |
| `scorpio/patches/0007-delete-attribute-with-datasetid.patch` | Deleting the instance of an attribute with a `datasetId` finds the instance |
| `scorpio/patches/0008-netty-with-security-fixes.patch` | The build takes Netty 4.1.141.Final instead of the Netty of Quarkus 3.28.4, which has a fixable CRITICAL vulnerability |
| `scorpio/test/` | Test of the built image (Datasets apart, subscriptions over a restart, paging, history, a tenant schema that disappears while Scorpio runs); the CI job gates the release tags |
| `scorpio/README.md`, `scorpio/patches/README.md` | Image, configuration, rights of the database user, operator notes |
| `dev-environment/ngsi-ld/` | Builds the image as `civitas/scorpio:6.0.1-patch11`, `SCORPIO_TENANT_ISOLATION=schema`, user `scorpio` (owner of the database `ngb`, `initdb/01-scorpio.sql`), no health check (distroless) |

### civitas-core-deployment#397

Branch `feat/397-scorpio-ngsild` of civitas-core-deployment: chart `charts/scorpio`
(Deployment, Service, PDB, non-root, read-only root file system, probes on
`/q/health/*`), database `ngsild` with PostGIS and a role without superuser and
without `CREATEDB`, Secret `db-ngsild`, NetworkPolicies (ingress only from
APISIX, NiFi, config adapter; egress to DNS, PostgreSQL, Kafka, the context
backend and the internet without private ranges), APISIX init container for the
plugin image (Q22), deny routes `/v1/contexts/*` (D7), component
`context-backend`, values for portal and config adapters, template tests.

Open for this design: the image `scorpio` of the platform (with the patches)
instead of an own build; `SCORPIO_TENANT_ISOLATION=schema`; the role `ngsild`
must own its database; remove the values `query.maxJoinLevel` and
`APISIX_NGSILD_RESOLVE_TARGETS`; the README of the component (one schema for
each Dataset, empty schema after a delete).

### civitas-core-platform#2542

- `portal-backend`: `NgsiLdContextService` (C9, D2, D8, D9), context links;
  `DataSetSagaPublisher` puts the documents into the release payload (C13).
- `config-adapter-api`: `NgsiLdSchema` (C4, value schemas for each payload form).

### civitas-core-platform#2543

- `portal-model`: `DataSinkType.NGSI_LD`, `ApiStandard.NGSI_LD`.
- `portal-backend`: `DataSinkService` (entity type rules, D5, D6, D9),
  `NgsiLdSinkReleaseValidator`, `NgsiLdProperties` (`civitas.ngsild.enabled`).
- `portal-frontend`: `NgsiLdPanel.tsx`, `ngsiLdService.ts`, node registry,
  validation and payload builder.
- `config-adapter-api`: `NgsiLdIds` (C1, C2).
- `config-adapter-nifi`: `NgsiLdSinkStage`, `NgsiLdSinkSpec`, fragment
  `put_ngsi_ld_entity.json` (Dataset ID, internal context URL, required
  attributes only with one Pipeline, AC-46).
- `nifi-extensions/nifi-ngsild-processors`: `PutNgsiLdEntity`, `EntityMapper`
  (C1, values against C4), `NgsiLdClient` (upsert with `options=update`,
  `NGSILD-Tenant`).
- `config-adapter-ngsild`: PROVISION and PRUNE; `config-adapter-flowable`
  `dataset-create.bpmn` (D13).

### civitas-core-platform#2544

- `config-adapter-apisix`: `NgsiLdGuardConfig` (C3), `NgsiLdGuardSettings`,
  `RouteAuthConfigurer` (labels C14), `PathRewrite`, `RouteUpstreams`; the
  route is never written without the guard.
- `apisix-plugins/ngsi-ld-guard`: plugin (`apisix/plugins/ngsi-ld-guard.lua`,
  `ngsi-ld-guard/rules.lua`) and tests (`t/run.lua`).
- `authz/rego`: `providers/frost_server.rego` (NGSI-LD path mapping, switch
  labels), `data/backends/frost_server/data.json`, `policy/ngsild.rego`,
  `policy/mask.rego`, tests.
- Context backend: `dev-environment/ngsi-ld/context-backend/`,
  `ContextStoreClient`, `ContextReconciler` (D11, D14, D17).
- `portal-frontend`: `NgsiLdApiConfigPage.tsx` (context links).

### civitas-core-platform#2545

Validation of the written entities in the plugin (`rules.lua`, input
validation, 400), the write switch as route label (D20) in
`providers/frost_server.rego`; portal-backend
and frontend: switch "Enable data writes" (migration `V1_2_33`).

### civitas-core-platform#2546

Temporal paths in `frost_server.rego` and `data.json` (READ); history switch in
C3, the plugin answers 503 when it is off; Scorpio `SCORPIO_HISTORY_AUTORECORDING` from the
same value.

### civitas-core-platform#2547

- Plugin: subscription ID (C2), `jsonldContext` (Q23), `timeInterval` rejected,
  list pages, form of the target and match against the allowlist;
  `policy/ngsild.rego`: owner, manager, anonymous, lifetime.
- `portal-backend`: `NotificationAllowlistPattern` (E5), named API fields
  "Enable subscriptions" and allowlist (migrations `V1_2_32`, `V1_2_34`).
- `portal-frontend`: `NotificationAllowlistField.tsx`.
- Shared test vectors: `apisix-plugins/ngsi-ld-guard/t/target-cases.json`.

### civitas-core-platform#2548

`config-adapter-ngsild`: `NgsiLdSagaHandler` (REMOVE_CONTEXTS, UNPROVISION),
`SubscriptionReconciler` (RECONCILE over the folders of the context store, D21;
deletes only, D22), `Subscriptions`, `EntityCleanup`, `ScorpioClient`
(tenant header), `AuthzClient`, `PayloadReadRights`; BPMN
`dataset-unrelease.bpmn`, `dataset-delete.bpmn`, `ngsild-reconcile.bpmn`.

## 13. Verification

Not verified in this design yet. `/verify` must cover:

- Isolation: two Datasets with the same entity ID, type and `idPattern`;
  reads, writes, history, `/types`, `/attributes`, `join` and subscriptions see
  only the own tenant (AC-7, AC-10, AC-11, AC-13, AC-17, AC-18, AC-22, AC-26,
  AC-28, AC-39 to AC-41).
- Tenant header: a client value is overwritten on the proxied request and on
  the own broker calls of the plugin; an NGSI-LD route is never written without
  the guard.
- Scorpio patches 0001 to 0004: tests in the image build; first access of a new
  tenant reads as empty; restart with subscriptions in named tenants; fail
  closed with an incomplete schema; the database user without `CREATEDB`.
- RECONCILE over the folders of the context store (D21), with the tenant
  header; PRUNE and UNPROVISION in the tenant.
- Switches as route labels (D20, AC-50, AC-51, AC-55, AC-56).
- Owner model, manager, anonymous subscriptions (AC-24 to AC-32, AC-44).
- Allowlist match without DNS (AC-29, AC-30) and the egress NetworkPolicy.
- Validation and the whole-batch rule (AC-19, AC-20, AC-43, AC-49), writes
  without a type checked against the types of the request context (D23).
- Subscriptions over unrelease and release (AC-33, AC-34), deletion on loss of
  rights, end of open data and switch off (AC-35, AC-36, AC-56), `timeInterval`
  rejected (D22).
- The Bruno folder `dataset-saga-ngsild` in the CI job `api-test-backend`, and
  the Rego, Lua and Java tests. The switches at a new release (AC-50, AC-55,
  AC-56), the allowlist pruning and a slug change have unit tests against a
  fake broker only.

## 14. Delivery

_Written by `/deliver`, one sub-section for each work item._

### civitas-core-deployment#397

- MR: https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-deployment/-/merge_requests/378
  (Draft, target `develop`), branch `feat/397-scorpio-ngsild`. Closes
  civitas-core-deployment#397. It must follow this design before review (12,
  "Open for this design").
- Merge after: the platform images `scorpio` and `ngsi-ld-guard` are published (Q22).

### civitas-core-platform#2542 to #2548

- Branch `feat/ngsi-ld-schema-per-tenant`; no MR yet. MR !976 belongs to the
  branch `feat/ngsi-ld-lean` of the variant with one shared tenant and is not
  the delivery of this design.
