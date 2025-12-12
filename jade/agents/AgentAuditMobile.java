import jade.core.Agent;
import jade.core.behaviours.OneShotBehaviour;
import jade.core.ContainerID;
import jade.lang.acl.ACLMessage;
import jade.core.AID;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * AgentAuditMobile
 * Créé par le serveur puis migre vers le container cible pour exécuter un audit local
 * Arguments attendus: targetContainerName, incidentId, targetHost
 */
public class AgentAuditMobile extends Agent {

    private String targetContainer = null;
    private String incidentId = null;
    private String targetHost = null;
    private String action = null; // renice, throttle, kill, or null

    protected void setup() {
        Object[] args = getArguments();
        if (args != null && args.length >= 3) {
            targetContainer = (String) args[0];
            incidentId = (String) args[1];
            targetHost = (String) args[2];
            if (args.length > 3 && args[3] != null) {
                action = (String) args[3];
            }
        }

        addBehaviour(new OneShotBehaviour() {
            public void action() {
                try {
                    String currentContainer = getContainerController().getContainerName();
                    if (targetContainer != null && !targetContainer.equals(currentContainer)) {
                        // Move to target container
                        doMove(new ContainerID(targetContainer, null));
                        // afterMove will perform the audit
                    } else {
                        // Already on target container, perform audit now
                        performAuditAndReport();
                        doDelete();
                    }
                } catch (Exception e) {
                    System.err.println("[AgentAuditMobile] Error during move/audit: " + e.getMessage());
                    doDelete();
                }
            }
        });
    }

    public void afterMove() {
        // Called after migration
        performAuditAndReport();
        doDelete();
    }

    private void performAuditAndReport() {
        try {
            String metrics = execCmd("python3 /home/rna/TP/scripts/monitor.py metrics");
            String bw = execCmd("python3 /home/rna/TP/scripts/monitor.py bandwidth 1");
            String procs = execCmd("python3 /home/rna/TP/scripts/monitor.py processes 5");

            String report = "{\"host\":\"" + (targetHost != null ? targetHost : getLocalName()) + "\"";
            report += ",\"incident\":\"" + (incidentId != null ? incidentId : "") + "\"";
            report += ",\"metrics\":" + safeJson(metrics);
            report += ",\"bandwidth\":" + safeJson(bw);
            report += ",\"processes\":" + safeJson(procs) + "}";

            ACLMessage msg = new ACLMessage(ACLMessage.INFORM);
            msg.addReceiver(new AID("server-agent", AID.ISLOCALNAME));
            msg.setConversationId("audit-report");
            msg.setContent(report);
            send(msg);
            System.out.println("[AgentAuditMobile] Audit report sent for " + (targetHost != null ? targetHost : getLocalName()));
            // Perform corrective action if requested
            if (action != null) {
                String actionResult = performAction(action, procs, bw, metrics);
                // send action result to server
                ACLMessage am = new ACLMessage(ACLMessage.INFORM);
                am.addReceiver(new AID("server-agent", AID.ISLOCALNAME));
                am.setConversationId("action-report");
                am.setContent("INCIDENT:" + (incidentId!=null?incidentId:"") + "|HOST:" + (targetHost!=null?targetHost:getLocalName()) + "|ACTION:" + action + "|RESULT:" + actionResult);
                send(am);
            }
        } catch (Exception e) {
            System.err.println("[AgentAuditMobile] performAuditAndReport error: " + e.getMessage());
        }
    }

    /**
     * Perform the corrective action: renice, throttle, or kill based on action string.
     * Uses simple parsing of procs JSON to find top PID.
     */
    private String performAction(String action, String procsJson, String bwJson, String metricsJson) {
        try {
            // find first pid in procsJson
            int idx = procsJson.indexOf("\"pid\"");
            String pid = "";
            if (idx != -1) {
                int colon = procsJson.indexOf(":", idx);
                int comma = procsJson.indexOf(",", colon);
                if (comma == -1) comma = procsJson.indexOf("}", colon);
                pid = procsJson.substring(colon+1, comma).replaceAll("[^0-9]", "").trim();
            }

            if (action.equalsIgnoreCase("renice")) {
                if (pid.isEmpty()) return "NO_PID_FOUND";
                String cmd = "sudo renice +10 -p " + pid;
                execCmd(cmd);
                return "RENICED_PID_" + pid;
            } else if (action.equalsIgnoreCase("throttle")) {
                // Apply tc throttle on eth0 to 5mbit (example)
                String cmd = "sudo tc qdisc replace dev eth0 root tbf rate 5mbit burst 32kbit latency 400ms";
                execCmd(cmd);
                return "THROTTLE_APPLIED_5mbit";
            } else if (action.equalsIgnoreCase("kill")) {
                if (pid.isEmpty()) return "NO_PID_FOUND";
                String cmd = "sudo kill -9 " + pid;
                execCmd(cmd);
                return "KILLED_PID_" + pid;
            } else {
                return "UNKNOWN_ACTION";
            }
        } catch (Exception e) {
            return "ACTION_ERROR:" + e.getMessage();
        }
    }

    private String execCmd(String cmd) throws Exception {
        Process process = Runtime.getRuntime().exec(cmd);
        BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()));
        StringBuilder output = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            output.append(line).append("\n");
        }
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            throw new Exception("Command failed: " + cmd);
        }
        return output.toString().trim();
    }

    private String safeJson(String s) {
        if (s == null) return "null";
        // If already a JSON (starts with { or [), return as-is, else quote string
        s = s.trim();
        if (s.startsWith("{") || s.startsWith("[")) return s;
        // Escape inner quotes
        s = s.replace("\\", "\\\\").replace("\"", "\\\"");
        return "\"" + s + "\"";
    }
}
