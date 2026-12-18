# End-to-end screenshots

These 40 images were captured on 2026-12-18 while driving the MIDlet by hand in
MicroEmulator 2.0.4 (via `scripts\run-client.bat`) against the local server
(`scripts\start-server.bat`, 127.0.0.1:8085) and the synthetic demo database.
Each image is the 226 x 552 phone window. Passwords are masked in every login
screen; no credential appears in any image.

The run was manual keyboard driving, not an automated test. It shows that each
path below worked at the time, once. It is not a regression suite.

| # | Screen | What it shows |
| --- | --- | --- |
| 01 | launcher | MIDlet list |
| 02 | login | empty sign-in form, server address shown |
| 03 | login, wrong password | "Invalid user name or password" (one failure, no lockout) |
| 04 | agent main menu | role `agent1` menu |
| 05-07 | policies | submenu, search form, results |
| 08-09 | policy (QUOTE) | detail and its menu (Back, Documents) |
| 10-12 | bind | confirmation, "Policy bound", menu after bind (adds Billing, Renew) |
| 13 | policy billing | premium, balance due, open invoice |
| 14-17 | endorsement | required-field refusal, filled form, refused outside the policy term, applied (premium change shown) |
| 18-19 | underwriting | submenu, moratoria list |
| 20-21 | claims (agent) | menu (search only), existing claim detail |
| 22-27 | billing and tasks | menus, task form, refusal for a non-user assignee, "Created", task list |
| 28 | sign out | back at the sign-in form |
| 29-30 | adjuster `adj1` | main menu (no Billing or Reports), claims menu with "Report a loss" |
| 31-32 | loss report refused | date before the policy term; date in the future |
| 33-36 | loss report accepted | form, filled form, "Claim CL00000055 opened", new claim detail |
| 37-40 | reserve | claim menu, change-reserve form, "Done", detail showing estimate 18,000.00 and reserve 15,000.00 |

## Not covered by this run

Claim payment with approval, billing payment entry, refunds, reports and CSV
export, document upload and viewing, correspondence, user and configuration
administration, audit search, running a batch job from the Operations screen,
change password, and session expiry. The server-side test suite covers some of
these without the phone screens; see `docs\STATUS.md`.

## Observed defect

The policy Billing screen labels the plan's installment count as "Payments"
(screen 13 shows "Payments 1" while the payments list below says none). The
label comes from `BillingScreens.java` line 100. It was not changed.
