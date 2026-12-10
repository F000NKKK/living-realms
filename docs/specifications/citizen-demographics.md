# Citizen demographics and modular appearance

Status: accepted gameplay direction; implementation and tuning pending.

## Founding

A newly founded capital starts with exactly four unrelated adult citizens: two male and two female. Generate names, appearance and individual traits from a persisted founding seed. Founding must be idempotent across retries and reloads. Restoring a marker or materializing an existing citizen never creates founders. Migration preserves existing individuals rather than generating a new crew. Subsequent population growth comes from births; immigration is outside this initial scope.

## Identity and genetics

Persist citizen identity separately from an immutable, versioned genetic profile and parent identities. Genetic loci have two alleles, sampled independently from the corresponding parent's alleles at birth. A versioned phenotype resolver maps these to visible traits, allowing recessive traits to reappear in later generations. Founder alleles are sampled from a configurable registry. These are fictional visual traits, not a medical model; skin tone and sex must not determine intelligence, personality or professional abilities.

Store compact palette and trait IDs in LRMS-owned ECS columns. Persist stable namespaced registry keys or a versioned dictionary, not transient runtime ordinal IDs. Use deterministic independent random streams for genetics, clothing and other traits so asset changes cannot change ancestry. Missing asset keys use explicit fallbacks without altering genetic data.

## Life cycle and households

Stages: infant, child, adolescent, adult and elder. Durations and growth curves are configurable; exact default balancing is pending. Only adults can become parents. Formation of households and births are autonomous abstract simulation events, dependent on willing eligible adults, food, housing and cooldowns. Do not assign founder couples automatically. No explicit sexual animation. Maintain parent/child links and reject close-relative pairings (at least parents, children, siblings, grandparents and first cousins). Unknown ancestry is not proof of unrelatedness. A four-founder population presents a long-term diversity bottleneck: keep kinship rules intact and expose demographic constraints to the player; a future approved immigration policy may address it.

Birth is a revision-validated atomic event creating one unique citizen, lineage and initial needs. Persist scheduled events and processed IDs to avoid duplicate births on reload. Aging advances in simulation time, independent of physical entity presence. Death and family records remain consistent after entity removal. Family names and genealogy are presentation features independent of genetic identifiers.

## Appearance and wardrobe

Separate genetic profile, resolved appearance, wardrobe, life stage and family components. Age changes body proportions, facial details, hair greying and clothing compatibility without overwriting inherited alleles. Haircuts and clothing changes are not inherited.

Compose original or explicitly licensed assets with independent texture slots: skin, face features, eyes, eyebrows, hair, facial hair, underlayer, shirt, trousers/skirt, outerwear, footwear, headwear, accessories and equipment. Use stable slot ordering, alpha masks, compatible model geometry and explicit occlusion rules for hair, hats and armor. Palette tint masks allow recoloring without duplicating textures. Data-driven variants specify age, body compatibility, climate, profession and affordability; choose random compatible combinations with deterministic fallback. Wardrobe is mutable and separate from genetic traits. Resource packs may add variants through versioned client asset manifests; server gameplay does not depend on texture files.

## Performance and platform

Logical citizens do not allocate GPU textures. Compose only visible appearances; use bounded reference-counted caches keyed by resolved layers, palette, model and resource generation, with render-thread upload/disposal and resource-reload invalidation. Evaluate texture atlas or composed-texture caching by measurement. Share client implementation in minecraft-common and wire all three loaders. Use LRMS budgets, partitioned ECS columns, due-event queues and revision-checked owner-side commits. No per-tick scan of all families, per-citizen worker or quadratic global partner search. Index eligible adults by settlement and bound candidate queries.

## Implementation and acceptance order

1. Inspect current founding and citizen persistence; extend archive schema compatibly and test four founders, idempotency and restore.
2. Implement pure deterministic genetics, trait registry and inheritance tests; integrate compact ECS storage.
3. Implement age transitions, family graph and bounded demographic events; test ancestry, birth uniqueness, capacity, reload and migration.
4. Implement original modular textures and client renderer; validate layers, age/sex compatibility, resource-pack additions and reload.
5. Verify client/server behavior on Fabric, NeoForge and Forge. Measure logical populations of 100, 1,000, 10,000 and 100,000, independently measuring visible actors, cache memory and demographic event cost.

No implementation or verification is claimed by this specification.
