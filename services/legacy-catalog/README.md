# legacy-catalog

A deliberately messy monolith that stands in for an aging catalog system. It is the starting point for the strangler-fig migration, in which traffic moves route by route to `catalog-service`.

- **Planned stack:** a single-module web app with a shared database and mixed concerns (on purpose)
- **Built in:** the strangler-fig migration work
