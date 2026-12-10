# Model Forge

The registry domain: the schemas and configuration documents the platform is built from, the
identity each one carries, and what the registry knows about how they refer to each other.
Definitions only — when a term here conflicts with how code or conversation uses it, resolve the
conflict and update this file.

## Artifacts

**Artifact**:
The unit the registry stores and versions. Each has one identity and a history of versions, and its
kind decides which contract it must satisfy on write.
_Avoid_: entry, record, document

**Element**:
A single schema — the smallest thing the registry addresses on its own. Other artifacts refer to
Elements rather than containing them.
_Avoid_: type, class, model, definition

**Data Structure**:
An artifact that groups Elements as its members. A different concept from the Portal Backend's
**Data Structure**, despite the shared name: that one is a tenant-curated asset whose versions
carry a release lifecycle, this one is the grouping in the registry it is translated into.
_Avoid_: schema set, model group, bundle

**Root**:
The one member of a Data Structure that is its entry point, named by the Data Structure's top-level
`$ref`. Every other member is reachable from it through `$ref`, directly or through other members.
A Data Structure may be stored without one, but not published. An Element is its own root.
_Avoid_: main type, top-level class

**Import**:
Turning one submitted document into artifacts — separating the members it declares into Elements and
recording the grouping that holds them. Distinct from storing an artifact whose identity the caller
already owns.
_Avoid_: upload, ingest, load

## Identity

**URN**:
The identifier every artifact carries. The registry is its sole authority: a caller may propose one,
but what the registry assigns is what the artifact is. It holds the artifact's UUID and never its
name, so a rename leaves every reference intact. A member Element's UUID derives from its
grouping's UUID and the member's key.
_Avoid_: id, key, name

**Logical URN**:
The identifier without a version — the artifact across its whole history. What one artifact uses to
refer to another when it means whichever version is current.
_Avoid_: base urn, unversioned id

**Versioned URN**:
The identifier of one exact version. What a reference uses when it must not move.
_Avoid_: full urn, pinned id

**Version line**:
The versions of one artifact that share a major. A minor is added to the line it counts from, above
the highest version of that line; a major opens a new line above the highest version the artifact
holds.
_Avoid_: branch, version family

**Pin**:
The versioned URN a write resolved to, returned by the write itself so a caller never has to read
back what it just stored.
_Avoid_: result id, assigned version

**Overwrite**:
Replacing the content of a stored version and the References it holds, keeping its number and every
Reference to it. An import that overwrites a Data Structure version gives a changed member Element a
new version, and an unchanged member keeps the version it holds, because other versions and other
Data Structures may pin it.
_Avoid_: update, edit in place

A number counts from the versions that exist, so a deleted major's number is assigned again when no
higher version remains, a deleted minor's when no higher version remains in its major. A pin names
a version: it names the same content until an Overwrite replaces that version's content, or until
the version is deleted and its number is assigned again. A caller overwrites only a version whose readers are
meant to follow it; every other write adds a version. A version the host adds for a Data Structure,
or with `alwaysAddsVersion` for any artifact, is added also when its content is empty or identical
to a stored version. A version an import preserves from upstream is
taken as given.

## References

**Reference**:
A recorded link from one artifact version to another artifact. References are what the registry
knows about the model beyond the content of each document.
_Avoid_: link, dependency, edge

**Unresolved reference**:
A reference whose target the registry no longer holds. Kept deliberately: the link still states what
the document said, and it resolves again if the target returns.
_Avoid_: dangling reference, broken link, orphan

**Foreign reference**:
A reference from a Data Structure's model to an artifact that is not the Data Structure's own. An
Element is a Data Structure's own when that Data Structure minted it — its UUID derives from the
Data Structure's UUID and a member key — or when that Data Structure lists it and none minted it.
Listing an Element another Data Structure minted does not make it one's own.
_Avoid_: external reference, cross-structure reference

**Data Set membership**:
The one kind of reference that does not by itself prevent its target from being deleted. It is
counted instead, so a member that belongs to a single Data Set can still be removed, while one
belonging to several cannot. A Data Structure's memberships are not counted: a Data Set only
groups it, and the Mapping or Data Sink that uses it holds the version it uses. A membership change
revises the Data Set's current version in place.
_Avoid_: dataset link, containment

**Part**:
An object inside one document that other documents name on its own, such as an API call of a Data
Source. The registry gives every part a key that stays across renames: a new part gets a new key; only
when a write has no keys at all, each part takes the key of the stored part with the same name.
_Avoid_: member (a Data Structure's Elements), item, sub-artifact

**Part reference**:
A field that names a part of another artifact by its key, such as the API call a Pipeline's source
node reads. It is checked on every write. A write that removes the part detaches the field from the
current version of every referrer, in place. A write may leave the field unset; a step that needs it
set, such as staging, asks which nodes name no part.
_Avoid_: member reference, sub-reference
