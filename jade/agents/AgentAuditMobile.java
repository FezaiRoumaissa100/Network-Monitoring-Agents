import jade.core.Agent;
import jade.core.behaviours.OneShotBehaviour;
import jade.core.Location;
import jade.lang.acl.ACLMessage;
import jade.core.AID;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * AgentAuditMobile - VERSION CORRIGÉE
 * Créé par le serveur puis migre vers le container cible pour exécuter un audit local
 * Arguments attendus: targetContainerName, incidentId, targetHost, action
 */
public class AgentAuditMobile extends Agent {

    private String targetContainer = null;
    private String incidentId = null;
    private String targetHost = null;
    private String action = null;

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

        System.out.println("[AgentAuditMobile] Créé - Target: " + targetContainer + " | Host: " + targetHost);

        addBehaviour(new OneShotBehaviour() {
            public void action() {
                try {
                    String currentContainer = here().getName();
                    System.out.println("[AgentAuditMobile] Container actuel: " + currentContainer);
                    
                    if (targetContainer != null && !targetContainer.equals(currentContainer)) {
                        System.out.println("[AgentAuditMobile] Tentative de migration vers: " + targetContainer);
                        
                        // CORRECTION : Utiliser here().getID() au lieu de new ContainerID
                        Location destination = here();
                        
                        // Chercher le container dans la plateforme
                        try {
                            jade.core.ContainerID cid = new jade.core.ContainerID();
                            cid.setName(targetContainer);
                            cid.setAddress(null); // JADE le résout automatiquement
                            
                            doMove(cid);
                            System.out.println("[AgentAuditMobile] Migration lancée vers " + targetContainer);
                        } catch (Exception e) {
                            System.err.println("[AgentAuditMobile] ERREUR migration: " + e.getMessage());
                            e.printStackTrace();
                            
                            // Si migration échoue, faire l'audit localement quand même
                            System.out.println("[AgentAuditMobile] Migration impossible, audit local");
                            performAuditAndReport();
                            doDelete();
                        }
                    } else {
                        System.out.println("[AgentAuditMobile] Déjà sur le bon container, audit immédiat");
                        performAuditAndReport();
                        doDelete();
                    }
                } catch (Exception e) {
                    System.err.println("[AgentAuditMobile] Erreur setup: " + e.getMessage());
                    e.printStackTrace();
                    doDelete();
                }
            }
        });
    }

    protected void afterMove() {
        System.out.println("[AgentAuditMobile] afterMove() appelé - Container: " + here().getName());
        performAuditAndReport();
        doDelete();
    }

    private void performAuditAndReport() {
        try {
            System.out.println("[AgentAuditMobile] Début audit sur " + here().getName());
            
            String metrics = execCmd("python3 /home/rna/TP/scripts/monitor.py metrics");
            String bw = execCmd("python3 /home/rna/TP/scripts/monitor.py bandwidth 1");
            String procs = execCmd("python3 /home/rna/TP/scripts/monitor.py processes 5");

            String report = "{\"host\":\"" + (targetHost != null ? targetHost : getLocalName()) + "\"";
            report += ",\"incident\":\"" + (incidentId != null ? incidentId : "") + "\"";
            report += ",\"container\":\"" + here().getName() + "\"";
            report += ",\"metrics\":" + safeJson(metrics);
            report += ",\"bandwidth\":" + safeJson(bw);
            report += ",\"processes\":" + safeJson(procs) + "}";

            ACLMessage msg = new ACLMessage(ACLMessage.INFORM);
            msg.addReceiver(new AID("server-agent", AID.ISLOCALNAME));
            msg.setConversationId("audit-report");
            msg.setContent(report);
            send(msg);
            
            System.out.println("[AgentAuditMobile] Rapport d'audit envoyé pour " + targetHost);
            
            // Exécuter l'action corrective
            if (action != null) {
                System.out.println("[AgentAuditMobile] Exécution action: " + action);
                String actionResult = performAction(action, procs, bw, metrics);
                
                ACLMessage am = new ACLMessage(ACLMessage.INFORM);
                am.addReceiver(new AID("server-agent", AID.ISLOCALNAME));
                am.setConversationId("action-report");
                am.setContent("INCIDENT:" + (incidentId!=null?incidentId:"") + 
                             "|HOST:" + (targetHost!=null?targetHost:getLocalName()) + 
                             "|ACTION:" + action + 
                             "|RESULT:" + actionResult);
                send(am);
                
                System.out.println("[AgentAuditMobile] Rapport d'action envoyé: " + actionResult);
            }
        } catch (Exception e) {
            System.err.println("[AgentAuditMobile] Erreur audit: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private String performAction(String action, String procsJson, String bwJson, String metricsJson) {
        try {
            // Trouver le premier PID dans le JSON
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
        s = s.trim();
        if (s.startsWith("{") || s.startsWith("[")) return s;
        s = s.replace("\\", "\\\\").replace("\"", "\\\"");
        return "\"" + s + "\"";
    }
}