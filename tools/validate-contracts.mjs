import Ajv2020 from "ajv/dist/2020.js";
import addFormats from "ajv-formats";
import fs from "node:fs";
import path from "node:path";
import YAML from "yaml";

const root = path.resolve(import.meta.dirname, "..");
const schemasDir = path.join(root, "contracts", "schemas");
const examplesDir = path.join(root, "contracts", "examples");
const openApiPath = path.join(root, "contracts", "openapi", "audixa-api.yaml");

const ajv = new Ajv2020({ allErrors: true, strict: true });
addFormats(ajv);

const schemas = new Map();
for (const fileName of fs.readdirSync(schemasDir)) {
  if (!fileName.endsWith(".schema.json")) {
    continue;
  }

  const filePath = path.join(schemasDir, fileName);
  const schema = JSON.parse(fs.readFileSync(filePath, "utf8"));
  schemas.set(schema.$id, schema);
  ajv.addSchema(schema);
}

const checks = [
  {
    schemaId: "https://audixa.local/schemas/audixa-work.schema.json",
    example: "work.example.json"
  },
  {
    schemaId: "https://audixa.local/schemas/audixa-sync-changes.schema.json",
    example: "sync-changes.example.json"
  }
];

for (const check of checks) {
  const validate = ajv.getSchema(check.schemaId);
  if (!validate) {
    throw new Error(`Schema not registered: ${check.schemaId}`);
  }

  const examplePath = path.join(examplesDir, check.example);
  const data = JSON.parse(fs.readFileSync(examplePath, "utf8"));
  if (!validate(data)) {
    console.error(validate.errors);
    throw new Error(`Invalid contract example: ${check.example}`);
  }
}

YAML.parse(fs.readFileSync(openApiPath, "utf8"));
console.log("Contracts validated.");
