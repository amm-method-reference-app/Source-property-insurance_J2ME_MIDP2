package com.amm.pi.midlet;

import javax.microedition.lcdui.Display;
import javax.microedition.midlet.MIDlet;

import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

/**
 * Handset client for the property-insurance training system. All business rules and authorisation live on the
 * application server; this MIDlet collects input, sends wire requests and shows the replies.
 */
public class PropertyInsuranceMidlet extends MIDlet {
    private static PropertyInsuranceMidlet self;
    private boolean started;

    public PropertyInsuranceMidlet() {
        self = this;
    }

    protected void startApp() {
        if (started) {
            return;
        }
        started = true;
        Ui.display = Display.getDisplay(this);
        String u = getAppProperty("PI-Server-URL");
        if (u != null && u.trim().length() > 0) {
            Api.url = u.trim();
        }
        showLogin(null);
    }

    protected void pauseApp() {
    }

    protected void destroyApp(boolean unconditional) {
    }

    static void exit() {
        try {
            self.destroyApp(true);
            self.notifyDestroyed();
        } catch (Exception e) {
            // nothing more to do
        }
    }

    static void showLogin(String message) {
        Who.clear();
        FormScreen f = new FormScreen("Sign in", "auth.login", "Sign in", null, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                Who.signIn(r);
                if (Who.mustChange) {
                    mustChangePassword();
                } else {
                    showMain();
                }
            }
        });
        f.text("username", "User name", "", 30, true);
        f.secret("password", "Password");
        f.append("Server: " + Api.url);
        f.addCommand(new javax.microedition.lcdui.Command("Exit", javax.microedition.lcdui.Command.EXIT, 5));
        f.setCommandListener(new LoginListener(f));
        if (message != null && message.length() > 0) {
            Ui.last = f;
            Ui.alert("Signed out", message, false, f);
            Ui.last = f;
        } else {
            f.open();
        }
    }

    /** Sends the sign-in form on OK and quits on Exit. */
    private static final class LoginListener implements javax.microedition.lcdui.CommandListener {
        private final FormScreen form;

        LoginListener(FormScreen form) {
            this.form = form;
        }

        public void commandAction(javax.microedition.lcdui.Command c, javax.microedition.lcdui.Displayable d) {
            if (c.getCommandType() == javax.microedition.lcdui.Command.EXIT) {
                exit();
            } else {
                form.commandAction(c, d);
            }
        }
    }

    static void signedOut(String message) {
        showLogin(message);
    }

    static void mustChangePassword() {
        Who.mustChange = true;
        FormScreen f = new FormScreen("Change password", "auth.password", "Change", null, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                Who.mustChange = false;
                Ui.notice("Password changed. Please sign in again.", new Action() {
                    public void run() {
                        Request out = new Request("auth.logout");
                        out.setToken(Who.token);
                        Api.exchangeQuietly(out);
                        showLogin(null);
                    }
                });
            }
        });
        f.append("You must choose a new password before continuing (at least 10 characters).");
        f.secret("oldPassword", "Current password");
        f.secret("newPassword", "New password");
        f.open();
    }

    static void showMain() {
        MenuScreen m = new MenuScreen(Ui.APP + " - " + Who.username, null);
        m.item("Dashboard", null, new Action() {
            public void run() {
                DashboardScreens.show();
            }
        });
        m.item("Customers", "CUSTOMER_VIEW", new Action() {
            public void run() {
                CustomerScreens.menu();
            }
        });
        m.item("Policies", "POLICY_VIEW", new Action() {
            public void run() {
                PolicyScreens.menu();
            }
        });
        m.item("Claims", "CLAIM_VIEW", new Action() {
            public void run() {
                ClaimScreens.menu();
            }
        });
        m.item("Underwriting", "UW_REVIEW,POLICY_VIEW", new Action() {
            public void run() {
                UnderwritingScreens.menu();
            }
        });
        m.item("Billing & reinsurance", "BILLING_VIEW,REINS_VIEW", new Action() {
            public void run() {
                BillingScreens.menu();
            }
        });
        m.item("Tasks & notices", null, new Action() {
            public void run() {
                WorkScreens.menu();
            }
        });
        m.item("Documents & letters", "DOC_VIEW", new Action() {
            public void run() {
                DocumentScreens.menu();
            }
        });
        m.item("Reports", "REPORT_VIEW", new Action() {
            public void run() {
                ReportScreens.menu();
            }
        });
        m.item("Administration", "ADMIN_USERS", new Action() {
            public void run() {
                AdminScreens.menu();
            }
        });
        m.item("Operations", "SYS_VIEW", new Action() {
            public void run() {
                AdminScreens.operations();
            }
        });
        m.item("Change password", null, new Action() {
            public void run() {
                changeOwnPassword();
            }
        });
        m.item("Sign out", null, new Action() {
            public void run() {
                signOut();
            }
        });
        Ui.home = m;
        m.open();
    }

    static void changeOwnPassword() {
        final javax.microedition.lcdui.Displayable back = Ui.last;
        FormScreen f = new FormScreen("Change password", "auth.password", "Change", back, new FormDone() {
            public void done(FormScreen form, Request sent, Response r) {
                Ui.alert(Ui.APP, "Password changed", false, back);
            }
        });
        f.secret("oldPassword", "Current password");
        f.secret("newPassword", "New password");
        f.open();
    }

    static void signOut() {
        Api.call(new Request("auth.logout"), new Reply() {
            void ok(Response r) {
                showLogin(null);
            }

            boolean failed(Response r) {
                showLogin(null);
                return true;
            }
        });
    }
}
