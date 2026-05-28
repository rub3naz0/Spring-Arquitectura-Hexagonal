# Data Quality Admin Specification

## Purpose

Admin endpoints allow an operator to review detected quality issues, inspect Tavily suggestions,
and approve or reject them. Approval writes the suggested value back to the source entity and
bumps the sync timestamp so mobile clients receive the updated record on their next sync.

## Requirements

### Requirement: List Quality Issues Endpoint

The system MUST expose `GET /api/admin/quality` returning all `data_quality` rows.
The endpoint SHOULD support a `status` query parameter to filter results.
The response MUST use a `DataQualityIssueDto` record with a `static from(DataQuality)` factory.

Valid status filter values: `missing`, `auto_found`, `approved`, `rejected`, `manual`.
An absent `status` param MUST return all rows regardless of status.

#### Scenario: List all pending issues

- GIVEN 3 rows exist with `status='auto_found'` and 2 with `status='missing'`
- WHEN `GET /api/admin/quality` is called without a status filter
- THEN the response body contains all 5 rows
- AND the HTTP status is 200

#### Scenario: Filter by status

- GIVEN 3 rows exist with `status='auto_found'` and 2 with `status='missing'`
- WHEN `GET /api/admin/quality?status=auto_found` is called
- THEN the response body contains exactly 3 rows
- AND each row has `status='auto_found'`

#### Scenario: Unknown status value

- GIVEN no rows match an unsupported status string
- WHEN `GET /api/admin/quality?status=invalid_value` is called
- THEN the response returns HTTP 400

### Requirement: Approve Suggestion Endpoint

The system MUST expose `POST /api/admin/quality/{id}/approve`. On approval:

1. The `data_quality` row with the given `id` MUST transition to `status='approved'`.
2. The suggested value MUST be written to the corresponding field on the source entity
   via the entity's `*WritePort`.
3. `SyncMetadataPort` MUST be called to update `last_modified` for the entity's resource type.

If the `id` does not exist, the system MUST return HTTP 404.
If the `data_quality` row has status `approved` or `rejected`, re-approval MUST return HTTP 409.

#### Scenario: Approve a sala phone suggestion

- GIVEN a `data_quality` row with `id=1`, `entity_type='sala'`, `field='phone'`, `status='auto_found'`, `suggested='+34 91 123 4567'`
- WHEN `POST /api/admin/quality/1/approve` is called
- THEN the `salas_concierto` record is updated with `phone='+34 91 123 4567'`
- AND the `data_quality` row transitions to `status='approved'`
- AND `sync_meta.last_modified` is bumped for the `salas-concierto` resource
- AND the HTTP status is 200

#### Scenario: Approve an artist genre suggestion

- GIVEN a `data_quality` row with `id=5`, `entity_type='artist'`, `field='genre'`, `status='auto_found'`, `suggested='Indie Rock'`
- WHEN `POST /api/admin/quality/5/approve` is called
- THEN the `artists` record is updated with `genre='Indie Rock'`
- AND `sync_meta.last_modified` is bumped for the `artists` resource
- AND the HTTP status is 200

#### Scenario: Approve non-existent row

- GIVEN no `data_quality` row exists with `id=999`
- WHEN `POST /api/admin/quality/999/approve` is called
- THEN the response is HTTP 404

#### Scenario: Re-approve already approved row

- GIVEN a `data_quality` row with `id=2` has `status='approved'`
- WHEN `POST /api/admin/quality/2/approve` is called
- THEN the response is HTTP 409

### Requirement: Reject Suggestion Endpoint

The system MUST expose `POST /api/admin/quality/{id}/reject`. On rejection:

1. The `data_quality` row MUST transition to `status='rejected'`.
2. The source entity MUST NOT be modified.
3. `SyncMetadataPort` MUST NOT be called.

If the `id` does not exist, the system MUST return HTTP 404.
If the row already has status `approved` or `rejected`, the system MUST return HTTP 409.

#### Scenario: Reject a suggestion

- GIVEN a `data_quality` row with `id=3`, `status='auto_found'`
- WHEN `POST /api/admin/quality/3/reject` is called
- THEN the `data_quality` row transitions to `status='rejected'`
- AND the source entity record is unchanged
- AND the HTTP status is 200

#### Scenario: Reject non-existent row

- GIVEN no `data_quality` row exists with `id=888`
- WHEN `POST /api/admin/quality/888/reject` is called
- THEN the response is HTTP 404

### Requirement: DataQualityIssueDto Shape

`DataQualityIssueDto` MUST be a Java record in `adapters/in/dto/` with a `static from(DataQuality)`
factory method. It MUST expose: `id`, `entityType`, `entityId`, `field`, `status`, `suggested`,
`source`, `updatedAt`. No Jackson annotations on the record itself — relying on the global
`ObjectMapper` camelCase configuration.

#### Scenario: DTO serializes correctly

- GIVEN a `DataQuality` domain record with all fields populated
- WHEN `DataQualityIssueDto.from(dataQuality)` is called and the result is serialized to JSON
- THEN the JSON keys are camelCase
- AND all fields match the source domain record

### Requirement: Approval Sync Bump Is Mandatory

Approving a suggestion MUST always bump `sync_meta.last_modified` for the affected resource, even
if the entity write itself did not change the persisted value (e.g., value was already equal).
This guarantees mobile clients always sync the latest state after an admin approval.

#### Scenario: Sync bump fires even if entity value was already correct

- GIVEN a sala already has `phone='+34 91 000 0000'` and a `data_quality` row suggests the same value
- WHEN `POST /api/admin/quality/{id}/approve` is called
- THEN `sync_meta.last_modified` for `salas-concierto` is updated
- AND the HTTP status is 200
