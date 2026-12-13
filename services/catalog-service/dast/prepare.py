"""Seeds synthetic data and writes a copy of the API spec whose examples point at it.

Without this, ZAP fills in random IDs and only ever tests the 404 responses. Operations that
destroy or change state (delete, deprecate, activate, ...) get a resource of their own, so they
can't remove what the other operations need.

Runs inside the ZAP image, which has PyYAML. Usage: prepare.py <spec.yaml> <output.yaml>
"""

import json
import sys
import urllib.request

import yaml

HOST = "http://app:8080"
API = HOST + "/api/v1"
TOKEN_FILE = "/auth/token"
USER_AGENT = "dast-setup"  # coverage.py ignores these requests

# current_values.js replaces these two with the current ETag and with a fresh value per request.
ETAG = '"dast-etag"'
UNIQUE = "dast-unique"


def call(method, path, body=None, etag=None):
    with open(TOKEN_FILE, encoding="ascii") as f:
        token = f.read().strip()
    headers = {"User-Agent": USER_AGENT, "Content-Type": "application/json", "Authorization": "Bearer " + token}
    if etag:
        headers["If-Match"] = etag
    data = None if body is None else json.dumps(body).encode()
    request = urllib.request.Request(API + path, data=data, headers=headers, method=method)
    with urllib.request.urlopen(request) as response:
        return json.load(response), response.headers["ETag"]


def definition(code, data_type="string", level="product", **extra):
    return {"code": code, "dataType": data_type, "level": level, "label": "Synthetic " + code,
            "filterable": True, "searchable": True, **extra}


def product_type(code):
    return {"code": code, "name": "Synthetic type", "attributes": [
        {"attributeCode": "potency", "required": True},
        {"attributeCode": "origin", "required": False},
        {"attributeCode": "flavor", "required": False}]}


def product(slug):
    return {"slug": slug, "name": "Synthetic softgels", "description": "Synthetic description",
            "brand": "Vitacat Basics", "productType": "vitamin", "form": "softgel",
            "dietaryTags": ["vegan"], "attributes": {"potency": 25, "origin": "synthetic"}}


def variant(sku):
    return {"sku": sku, "packQuantity": 120, "packUnit": "count", "servingsPerContainer": 120,
            "attributes": {"flavor": "vanilla"}}


def editable(body, *permanent):
    return {k: v for k, v in body.items() if k not in permanent}


def add_product(name):
    return call("POST", "/products", product(name))[0]["id"]


def add_variant(product_id, sku):
    return call("POST", f"/products/{product_id}/variants", variant(sku))[0]["id"]


def transition(path, body=None):
    _, etag = call("GET", path.rsplit("/", 1)[0])
    call("POST", path, body, etag)


def active_product(name, sku):
    product_id = add_product(name)
    variant_id = add_variant(product_id, sku)
    transition(f"/products/{product_id}/activate", {"variantIds": [variant_id]})
    return product_id, variant_id


def seed():
    """Returns {operationId: (path parameters, request body)}."""
    potency = definition("potency", "decimal", unit="mg", constraints={"min": 0, "max": 5000})
    origin = definition("origin", constraints={"maxLength": 200, "pattern": "[a-z ]+"})
    flavor = definition("flavor", "enum", "variant", allowedValues=["unflavored", "vanilla"])
    for body in (potency, origin, flavor, definition("to_delete"), definition("to_deprecate")):
        call("POST", "/attribute-definitions", body)
    for code in ("vitamin", "to-delete", "to-deprecate"):
        call("POST", "/product-types", product_type(code))

    main, main_variant = active_product("main-product", "VC-MAIN-1")
    add_product("second-product")  # so that the list has a second page
    to_activate = add_product("to-activate")
    to_activate_variant = add_variant(to_activate, "VC-ACTIVATE-1")
    to_discontinue, _ = active_product("to-discontinue", "VC-DISCONTINUE-1")
    to_reactivate, to_reactivate_variant = active_product("to-reactivate", "VC-REACTIVATE-1")
    transition(f"/products/{to_reactivate}/discontinue")
    variant_to_discontinue = add_variant(main, "VC-MAIN-2")
    transition(f"/products/{main}/variants/{variant_to_discontinue}/activate")

    p = {"productId": main}
    return {
        "listProducts": ({}, None),
        "createProduct": ({}, product(UNIQUE)),
        "getProduct": (p, None),
        "updateProduct": (p, product("main-product")),
        "deleteProduct": ({"productId": add_product("to-delete")}, None),
        "activateProduct": ({"productId": to_activate}, {"variantIds": [to_activate_variant]}),
        "discontinueProduct": ({"productId": to_discontinue}, None),
        "reactivateProduct": ({"productId": to_reactivate}, {"variantIds": [to_reactivate_variant]}),
        "listVariants": (p, None),
        "createVariant": (p, variant(UNIQUE.upper())),
        "getVariant": ({**p, "variantId": main_variant}, None),
        "updateVariant": ({**p, "variantId": main_variant}, variant("VC-MAIN-1")),
        "deleteVariant": ({**p, "variantId": add_variant(main, "VC-MAIN-3")}, None),
        "activateVariant": ({**p, "variantId": add_variant(main, "VC-MAIN-4")}, None),
        "discontinueVariant": ({**p, "variantId": variant_to_discontinue}, None),
        "listProductTypes": ({}, None),
        "createProductType": ({}, product_type(UNIQUE)),
        "getProductType": ({"productTypeCode": "vitamin"}, None),
        "updateProductType": ({"productTypeCode": "vitamin"}, editable(product_type("vitamin"), "code")),
        "deleteProductType": ({"productTypeCode": "to-delete"}, None),
        "deprecateProductType": ({"productTypeCode": "to-deprecate"}, None),
        "listAttributeDefinitions": ({}, None),
        "createAttributeDefinition": ({}, definition(UNIQUE.replace("-", "_"))),
        "getAttributeDefinition": ({"attributeCode": "origin"}, None),
        "updateAttributeDefinition": ({"attributeCode": "origin"},
                                      editable(origin, "code", "dataType", "level", "unit")),
        "deleteAttributeDefinition": ({"attributeCode": "to_delete"}, None),
        "deprecateAttributeDefinition": ({"attributeCode": "to_deprecate"}, None),
    }


def query_examples():
    products_cursor = call("GET", "/products?limit=1")[0]["nextCursor"]
    definitions_cursor = call("GET", "/attribute-definitions?limit=1")[0]["nextCursor"]
    return {
        "listProducts": {"slug": "main-product", "productType": "vitamin", "brand": "Vitacat Basics",
                         "form": "softgel", "dietaryTag": "vegan", "lifecycleState": "active",
                         "limit": 20, "cursor": products_cursor},
        "listProductTypes": {"status": "active"},
        "listAttributeDefinitions": {"level": "product", "status": "active", "limit": 20,
                                     "cursor": definitions_cursor},
    }


def resolve(spec, node):
    while "$ref" in node:
        target = spec
        for part in node["$ref"].lstrip("#/").split("/"):
            target = target[part]
        node = target
    return node


def fill_in(spec, seeded, queries):
    spec["servers"] = [{"url": API}]
    for path, item in spec["paths"].items():
        shared = item.pop("parameters", [])
        for method, operation in item.items():
            name = operation["operationId"]
            if name not in seeded:
                sys.exit(f"{name} is in the spec but has no seed data: add it to prepare.py")
            path_values, body = seeded[name]
            values = {**path_values, **queries.get(name, {}), "If-Match": ETAG}
            parameters = [dict(resolve(spec, p)) for p in shared + operation.get("parameters", [])]
            for parameter in parameters:
                parameter["example"] = values[parameter["name"]]
                if parameter["in"] == "query":
                    # ZAP sends arrays as JSON text and ignores examples of enums; both would make
                    # its baseline request invalid, and every attack on it would stop at 400.
                    parameter["schema"] = {"type": "string"}
                    parameter.pop("style", None)
                    parameter.pop("explode", None)
            operation["parameters"] = parameters
            if body is not None:
                operation["requestBody"]["content"]["application/json"]["example"] = body


def main(source, target):
    with open(source, encoding="utf-8") as f:
        spec = yaml.safe_load(f)
    fill_in(spec, seed(), query_examples())
    with open(target, "w", encoding="utf-8") as f:
        yaml.safe_dump(spec, f, sort_keys=False)


if __name__ == "__main__":
    main(*sys.argv[1:])
