# Especificación del formato RHUB (v1.0)

Un archivo `.rhub` es un contenedor **ZIP estándar** que agrupa una investigación completa y permite su portabilidad e importación segura sin depender de servicios en la nube.

## Estructura inicial

```text
investigacion.rhub (ZIP)
├── manifest.json       # Metadatos principales y estructura del documento
├── investigation.md    # Documento legible en Markdown (5 secciones)
├── sources.json        # Listado detallado de fuentes y estados de extracción/verificación
├── images/             # Imágenes locales verificadas (implementado desde 0.2.1.2; opcional)
└── metadata/
    └── info.json       # Información del generador y fecha ISO de exportación
```

## Extensiones previstas (sin implementar aún)

El manifiesto reserva el arreglo `futureExtensions` para admitir sin romper compatibilidad:
- `images/` *(implementado desde `0.2.1.2` con validación de magic bytes y prefijo interno `rhub-zip:`)*
- `tables/` *(pendiente como carpeta separada; las tablas ya se serializan dentro de `sources.json` desde `0.2.1.3`)*
- `code/`
- `attachments/`
- `history/`

## Esquema de `manifest.json`

| Campo | Tipo | Descripción |
| --- | --- | --- |
| `format` | String | Siempre `"RHUB"`. |
| `formatVersion` | String | Versión del esquema (`"1.0"`). |
| `appVersion` | String | Versión completa de la app (`"0.1.0.0.0.2026"`). |
| `appPublicVersion` | String | Versión pública (`"0.1"`). |
| `researchId` | String | Identificador único UUID original. |
| `title` | String | Título de la investigación. |
| `queryDescription` | String | Descripción principal de qué se investigó. |
| `expectedResults` | String | Resultados esperados (opcional). |
| `status` | String | `PENDING`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED` o `ERROR`. |
| `progressPercent` | Int | Progreso entre `0` y `100`. |
| `createdAt` / `updatedAt` / `exportedAt` | Long | Marcas de tiempo en milisegundos epoch UTC. |
| `summary` | String | 1. Resumen breve. |
| `development` | String | 3. Desarrollo textual. |
| `supplementaryMaterial` | String | 4. Material complementario. |
| `provisionalSynthesis` | String | 5. Síntesis provisional. |
| `errorMessage` | String? | Último error registrado (si existe). |
| `importedFrom` | String? | Origen de importación previa (si aplica). |
| `sourceCount` | Int | Cantidad de fuentes en `sources.json`. |
| `sections` | List\<String\> | Nombres ordenados de las 5 secciones. |
| `entries` | Object | Rutas internas principales. |
| `futureExtensions` | List\<String\> | Carpetas reservadas para versiones futuras. |

## Reglas de seguridad al importar

1. Se rechaza cualquier entrada ZIP con ruta absoluta (`/`, `\`, `C:\`), caracteres nulos o secuencias `..`.
2. Se valida la ruta canónica contra un directorio raíz virtual para impedir ataques **Zip Slip**.
3. Límite máximo de entradas: `128`.
4. Límite máximo de tamaño total descomprimido: `25 MB`.
5. Límite máximo de imágenes empaquetadas por archivo: `12 MB` (y `3 MB` por imagen individual, validadas por *magic bytes*).
6. No se ejecuta ni extrae código dinámico ni binarios ejecutables.
7. Si una imagen no existe, está vacía, supera los límites (`3 MB` individual / `12 MB` total), falla al leerse o no supera la validación de *magic bytes*, se excluye del archivo y su estado se degrada de forma coherente (`FAILED`, `SKIPPED_LIMIT` o `UNSUPPORTED_FORMAT`, nunca `DOWNLOADED` con `localPath = null`). Al importar paquetes heredados con `localPath = null` y estado `DOWNLOADED`, el estado se normaliza a `DETECTED` y se recalculan los contadores.
