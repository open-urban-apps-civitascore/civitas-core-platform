# DataStructure Versions

> Versions are nested resources under a DataStructure. Creating a DataStructure adds its DRAFT
> version 1.0.0 with an empty model; `dataStructureVersionId` is that version's id.

## TC-DSTV-01 – Get All DataStructure Versions

**Precondition:** `dataStructureId` is set.

**Request**
```
GET {{baseUrl}}/datastructures/:dataStructureId/versions
```

Optional query parameters (disabled by default):
- `page` (e.g. `0`)
- `size` (e.g. `20`)
- `sort` (e.g. `createdAt,DESC`)

**Expected Response**
- Status: `200 OK`
- Body contains a paginated list of versions for the given DataStructure

---

## TC-DSTV-02 – Get DataStructure Version by ID

**Precondition:** `dataStructureId` and `dataStructureVersionId` are set.

**Request**
```
GET {{baseUrl}}/datastructures/:dataStructureId/versions/:id
```

**Expected Response**
- Status: `200 OK`
- Body contains the version with matching `id`

---

## TC-DSTV-03 – Create DataStructure Version

**Precondition:** `dataStructureId` is set; the DataStructure has version 1.0.0.

**Request**
```
POST {{baseUrl}}/datastructures/:dataStructureId/versions

Content-Type: application/json

{
  "versionIncrement": "MAJOR",
  "description": "Second version"
}
```

`versionIncrement` is required: `MAJOR` gives the next major above the highest version, `MINOR`
the next minor in the major of the optional `baseVersionId`, by default the highest version's.

**Expected Response**
- Status: `201 Created`
- Body is a DRAFT version `2.0.0` with a `modelUrn` and an empty model
- Without `versionIncrement`: `400 Bad Request` with type `VALIDATION_FAILED`
- The body can also hold `model`, `styles`, `modelName` and `importedStructureUrns`, as in TC-DSTV-04; the version then holds that model, and a model a replace refuses answers `400` and adds no version

**System Impact**

| System | Expected Change | Verified |
|---|---|---|
| Backend | Version record created in `portal_backend` DB, pinned to an empty model version in the model registry | ☐ |
| Config Adapter | — | ☐ |
| External System | — | ☐ |

---

## TC-DSTV-04 – Update DataStructure Version (Full)

**Precondition:** `dataStructureId` and `dataStructureVersionId` are set; the version is a DRAFT.

**Request**
```
PUT {{baseUrl}}/datastructures/:dataStructureId/versions/:id

Content-Type: application/json

{
  "description": "Updated version",
  "modelName": "StudentDatabaseModel1",
  "model": {
    "$schema": "https://json-schema.org/draft/2020-12/schema",
    "title": "StudentDatabaseModel1",
    "$ref": "#/$defs/Student",
    "$defs": {
      "Student": {
        "type": "object",
        "properties": {
          "attribut": { "type": "string" }
        }
      }
    }
  },
  "styles": {}
}
```

**Expected Response**
- Status: `200 OK`
- Body reflects the updated values; `version` stays `1.0.0`
- An absent `model` keeps the stored model; `"model": {}` empties it
- A model with content is a `$defs` library; a model with a shape of its own: `400 Bad Request`

**System Impact**

| System | Expected Change | Verified |
|---|---|---|
| Backend | Version record updated in `portal_backend` DB | ☐ |
| Config Adapter | — | ☐ |
| External System | — | ☐ |

---

## TC-DSTV-05 – Update DataStructure Version (Partial)

**Precondition:** `dataStructureId` and `dataStructureVersionId` are set.

**Request**
```
PATCH {{baseUrl}}/datastructures/:dataStructureId/versions/:id

Content-Type: application/json

{
  "description": "Patched version description"
}
```

**Expected Response**
- Status: `200 OK`
- Body reflects the updated `description`; other fields remain unchanged

**System Impact**

| System | Expected Change | Verified |
|---|---|---|
| Backend | Version `description` updated in `portal_backend` DB; other fields unchanged | ☐ |
| Config Adapter | — | ☐ |
| External System | — | ☐ |

---

## TC-DSTV-06 – Delete DataStructure Version

**Precondition:** `dataStructureId` and `duplicatedVersionId` are set (TC-DSTV-10 ran). Nothing
references the duplicate.

**Request**
```
DELETE {{baseUrl}}/datastructures/:dataStructureId/versions/:id
```

**Expected Response**
- Status: `204 No Content`
- A version that a Data source, Data sink, Mapping or other model references: `409 Conflict` with
  type `RESOURCE_IN_USE`
- A version of another data structure: `404 Not Found`

**Verification:** Issue TC-DSTV-02 for `duplicatedVersionId` and confirm a `404` response.

**System Impact**

| System | Expected Change | Verified |
|---|---|---|
| Backend | Version record removed from `portal_backend` DB; its model version removed from the model registry, other versions of its major stay | ☐ |
| Config Adapter | — | ☐ |
| External System | — | ☐ |

---

## TC-DSTV-07 – Release DataStructure Version

**Precondition:** `dataStructureId` and `dataStructureVersionId` are set; version is in draft state.

**Request**
```
POST {{baseUrl}}/datastructures/:dataStructureId/versions/:versionId/release
```

**Expected Response**
- Status: `200 OK`
- Body reflects the version in released state

**System Impact**

| System | Expected Change | Verified |
|---|---|---|
| Backend | Version status updated to released in `portal_backend` DB | ☐ |
| Config Adapter | — | ☐ |
| External System | — (the model/JSON Schema is persisted on the version in `portal_backend`) | ☐ |

---

## TC-DSTV-08 – Unrelease DataStructure Version

**Precondition:** `dataStructureId` and `dataStructureVersionId` are set; version is in released state.

**Request**
```
POST {{baseUrl}}/datastructures/:dataStructureId/versions/:versionId/unrelease
```

**Expected Response**
- Status: `200 OK`
- Body reflects the version returned to draft state

**System Impact**

| System | Expected Change | Verified |
|---|---|---|
| Backend | Version status reverted to draft in `portal_backend` DB | ☐ |
| Config Adapter | — | ☐ |
| External System | — | ☐ |

---

## TC-DSTV-09 – Update Released Version Meta

**Precondition:** `dataStructureId` and `dataStructureVersionId` are set; version is in released state.

**Request**
```
PATCH {{baseUrl}}/datastructures/:dataStructureId/versions/:versionId/released/meta

Content-Type: application/json

{
  "description": "Updated version description"
}
```

**Expected Response**
- Status: `200 OK`
- Released version metadata is updated
- `model`, `styles` or `modelName` in the body: `400 Bad Request`

**System Impact**

| System | Expected Change | Verified |
|---|---|---|
| Backend | Released version metadata updated in `portal_backend` DB | ☐ |
| Config Adapter | — | ☐ |
| External System | — | ☐ |

---

## TC-DSTV-10 – Duplicate DataStructure Version

**Precondition:** `dataStructureId` and `dataStructureVersionId` (the source version) are set. The
source version is in draft or released state.

**Request**
```
POST {{baseUrl}}/datastructures/:dataStructureId/versions/:versionId/duplicate

Content-Type: application/json

{
  "versionIncrement": "MAJOR"
}
```

**Expected Response**
- Status: `201 Created`
- `Location` header pointing at the new version
- Body is a new version with a fresh `id`, `dataStructureVersionStatus: "DRAFT"`, and the
  `description`, `modelName` and `importedStructureUrns` of the source
- `model` and `styles` are those of the source version, also when a later version exists
- `versionIncrement` `MAJOR` gives the next major after the highest existing version, for example
  `3.0.0` for a copy of `1.0.0` while `2.0.0` exists; `MINOR` gives the next minor in the major
  of `baseVersionId`, by default the source's
- Without `versionIncrement`: `400 Bad Request`
- A version of another data structure: `404 Not Found`

**System Impact**

| System | Expected Change | Verified |
|---|---|---|
| Backend | New version record in `portal_backend` DB, pinned to the registry's copy of the source model | ☐ |
| Config Adapter | — | ☐ |
| External System | — | ☐ |

---

## TC-DSTV-11 – Duplicate DataStructure Version Twice

**Precondition:** TC-DSTV-10 ran once against the same `dataStructureVersionId`.

**Request**
```
POST {{baseUrl}}/datastructures/:dataStructureId/versions/:versionId/duplicate

Content-Type: application/json

{
  "versionIncrement": "MINOR"
}
```

**Expected Response**
- Status: `201 Created`
- Body is a version distinct from the first duplicate, with the next minor in the source's major,
  for example `1.1.0` for a source `1.0.0`

**System Impact**

| System | Expected Change | Verified |
|---|---|---|
| Backend | Second new version record in `portal_backend` DB, with its own registry pin | ☐ |
| Config Adapter | — | ☐ |
| External System | — | ☐ |
