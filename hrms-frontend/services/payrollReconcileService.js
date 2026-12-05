// S-23  Payroll reconciliation (Naresh, N-28):  GET /api/v1/payroll/reconcile/{month}
// Compares the gross salary of the Payroll module with the Attendance / salary-structure based gross.
// The exact field names of the backend reply are not fixed yet, so several likely names are accepted.
// If nothing can be recognised the page shows the raw reply, so the names can be added here.
import { request } from "./api";
import { ENDPOINTS } from "./endpoints";

const num = (v) => {
  const n = Number(v);
  return Number.isFinite(n) ? n : 0;
};
const pick = (o, keys) => {
  for (const k of keys) if (o && o[k] !== undefined && o[k] !== null && o[k] !== "") return o[k];
  return undefined;
};

const PAYROLL_KEYS = ["payrollGross", "payrollGrossSalary", "payrollAmount", "payrollTotal", "grossSalary", "payroll"];
const OTHER_KEYS = [
  "attendanceGross", "attendanceGrossSalary", "attendanceBasedGross", "attendanceAmount",
  "structureGross", "expectedGross", "structureGrossSalary", "attendance",
];

const normalizeRow = (r, i) => {
  const payroll = num(pick(r, PAYROLL_KEYS));
  const other = num(pick(r, OTHER_KEYS));
  const diffRaw = pick(r, ["difference", "discrepancy", "variance", "diff", "discrepancyAmount"]);
  const id = r.employeeId ?? r.employee?.id ?? i;
  return {
    key: `${id}-${i}`,
    employeeId: id,
    name: r.employeeName || r.name || r.employee?.fullName || r.employee?.name || `Employee ${id}`,
    payroll,
    attendance: other,
    difference: diffRaw === undefined ? payroll - other : num(diffRaw),
    reason: r.reason || r.message || r.remarks || "",
  };
};

export const normalizeReconcile = (d) => {
  const data = d || {};
  const listRaw = Array.isArray(data)
    ? data
    : data.discrepancies ?? data.employeeDiscrepancies ?? data.employees ?? data.items ?? data.rows ?? data.details ?? [];
  const rows = (Array.isArray(listRaw) ? listRaw : []).map(normalizeRow);
  const sum = (f) => rows.reduce((t, r) => t + r[f], 0);
  const totalPayroll = pick(data, ["payrollTotalGross", "totalPayrollGross", "payrollGrossTotal", "totalPayroll", "payrollGross"]);
  const totalOther = pick(data, [
    "attendanceExpectedGross", "totalAttendanceGross", "attendanceGrossTotal", "totalStructureGross", "structureGrossTotal",
    "totalAttendance", "attendanceGross", "structureGross",
  ]);
  return {
    month: data.month || data.payrollMonth || "",
    totalPayroll: totalPayroll === undefined ? sum("payroll") : num(totalPayroll),
    totalAttendance: totalOther === undefined ? sum("attendance") : num(totalOther),
    status: data.balanced === true ? "BALANCED" : data.balanced === false ? "UNBALANCED" : String(data.status || "").toUpperCase(),
    rows,
    recognised: rows.length > 0 || totalPayroll !== undefined || totalOther !== undefined,
    raw: d,
  };
};

export const getReconciliation = async (month) =>
  normalizeReconcile(await request(ENDPOINTS.payrollReconcile(month)));
