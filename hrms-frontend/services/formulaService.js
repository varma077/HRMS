// S-21  Server side of the formula builder.
//  - evaluate : POST /api/v1/payroll/evaluate-formula   (Naresh, N-21)  -> check a formula with the real engine
//  - save     : POST /api/v1/payroll/components         a component whose value is a formula
// SWITCH: the component table gets the "formula_string" column with Varma's V-26. Until the backend accepts
// it, a formula component is saved as a FIXED amount (the calculated value). Set SEND_FORMULA = true when ready.
import { request } from "./api";

export const SEND_FORMULA = false;

const EVALUATE_URL = "/api/v1/payroll/evaluate-formula";
const COMPONENTS_URL = "/api/v1/payroll/components";

const pickNumber = (d) => {
  if (typeof d === "number") return d;
  for (const k of ["result", "value", "amount", "evaluatedValue", "output"]) {
    const n = Number(d?.[k]);
    if (d?.[k] !== undefined && d?.[k] !== null && Number.isFinite(n)) return n;
  }
  return null;
};

// -> { ok: true, value } | { ok: false, error }
export const evaluateFormulaRemote = async (formula, variables) => {
  try {
    const d = await request(EVALUATE_URL, { method: "POST", body: JSON.stringify({ formula, variables }) });
    const value = pickNumber(d);
    if (value === null) return { ok: false, error: "The server answered, but the result could not be read.", raw: d };
    return { ok: true, value };
  } catch (err) {
    return { ok: false, error: err.message || "The server could not check the formula." };
  }
};

// one component of kind FORMULA
export const saveFormulaComponent = ({ name, type, formula, amount }) =>
  request(COMPONENTS_URL, {
    method: "POST",
    body: JSON.stringify(
      SEND_FORMULA
        ? { name, type, calculationType: "FORMULA", formulaString: formula, defaultValue: amount }
        : { name, type, calculationType: "FIXED", defaultValue: amount }
    ),
  });
