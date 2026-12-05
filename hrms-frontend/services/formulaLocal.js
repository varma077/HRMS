// S-21 / S-22  Small, SAFE formula calculator (no eval).
// Supports: numbers, variable names (Basic, HRA ...), + - * / and ( ).  Example: "Basic * 0.40 + 500"
// It mirrors what the backend formula engine (N-21) does, so the screen can show a live result
// before anything is saved.

const OPS = { "+": 1, "-": 1, "*": 2, "/": 2 };

export const tokenize = (text) => {
  const tokens = [];
  const re = /\s*(\d+(?:\.\d+)?|[A-Za-z_][A-Za-z0-9_]*|[-+*/()])/y;
  let pos = 0;
  const s = String(text || "");
  while (pos < s.length) {
    re.lastIndex = pos;
    const m = re.exec(s);
    if (!m) {
      if (/^\s*$/.test(s.slice(pos))) break;
      return { ok: false, error: `Unexpected character near "${s.slice(pos).trim().slice(0, 5)}"` };
    }
    tokens.push(m[1]);
    pos = re.lastIndex;
  }
  return { ok: true, tokens };
};

// returns { ok, value } or { ok:false, error }
export const evaluateFormula = (text, vars = {}) => {
  const t = tokenize(text);
  if (!t.ok) return t;
  if (t.tokens.length === 0) return { ok: false, error: "The formula is empty." };

  const out = [];
  const stack = [];
  let prev = "start"; // start | value | op | open
  for (const tok of t.tokens) {
    if (/^\d/.test(tok) || /^[A-Za-z_]/.test(tok)) {
      if (prev === "value" || prev === "close") return { ok: false, error: "Two values are next to each other." };
      out.push(tok);
      prev = "value";
    } else if (tok === "(") {
      if (prev === "value" || prev === "close") return { ok: false, error: "An operator is missing before '('." };
      stack.push(tok);
      prev = "open";
    } else if (tok === ")") {
      if (prev === "op" || prev === "open" || prev === "start") return { ok: false, error: "A value is missing before ')'." };
      while (stack.length && stack[stack.length - 1] !== "(") out.push(stack.pop());
      if (!stack.length) return { ok: false, error: "A ')' has no matching '('." };
      stack.pop();
      prev = "close";
    } else {
      // operator; a leading "-" is a negative sign
      if (prev === "start" || prev === "open" || prev === "op") {
        if (tok === "-") {
          out.push("0");
          stack.push("~"); // unary minus (0 - value)
          prev = "op";
          continue;
        }
        return { ok: false, error: `'${tok}' is in the wrong place.` };
      }
      while (stack.length && stack[stack.length - 1] !== "(" && (OPS[stack[stack.length - 1]] || 1) >= OPS[tok]) out.push(stack.pop());
      stack.push(tok);
      prev = "op";
    }
  }
  if (prev === "op" || prev === "open") return { ok: false, error: "The formula ends too early." };
  while (stack.length) {
    const top = stack.pop();
    if (top === "(") return { ok: false, error: "A '(' is not closed." };
    out.push(top);
  }

  const st = [];
  for (const tok of out) {
    if (/^\d/.test(tok)) st.push(Number(tok));
    else if (/^[A-Za-z_]/.test(tok)) {
      if (!(tok in vars)) return { ok: false, error: `Unknown name "${tok}".` };
      st.push(Number(vars[tok]) || 0);
    } else {
      const b = st.pop();
      const a = st.pop();
      if (a === undefined || b === undefined) return { ok: false, error: "The formula is not valid." };
      const op = tok === "~" ? "-" : tok;
      if (op === "/" && b === 0) return { ok: false, error: "Division by zero." };
      st.push(op === "+" ? a + b : op === "-" ? a - b : op === "*" ? a * b : a / b);
    }
  }
  if (st.length !== 1 || !Number.isFinite(st[0])) return { ok: false, error: "The formula is not valid." };
  return { ok: true, value: Math.round(st[0] * 100) / 100 };
};

// "Special Allowance" -> "SpecialAllowance"   ("Basic Salary" -> "Basic")
export const variableName = (componentName, isBasic = false) =>
  isBasic ? "Basic" : String(componentName || "").replace(/[^A-Za-z0-9_]/g, "").replace(/^(\d)/, "_$1");
