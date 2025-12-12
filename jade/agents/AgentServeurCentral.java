import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.lang.acl.ACLMessage;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.util.List;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.Collections;
import java.util.UUID;

import jade.lang.acl.ACLMessage;
import jade.core.AID;

/**
 * Agent Serveur Central
 * Reçoit les alertes des agents locaux
 * Stocke dans la base de données
 */
public class AgentServeurCentral extends Agent {
    
    private String dbPath = "/home/rna/TP/database/anomalies.db";
    private String logPath = "/home/rna/TP/logs/server.log";
    private Connection dbConnection;
    
    // Aggregation / incident detection
    private final List<Alert> recentAlerts = Collections.synchronizedList(new ArrayList<Alert>());
    private int windowSeconds = 60; // fenêtre d'agrégation
    private int thresholdCollective = 3; // si >= 3 hosts alors collectif (configurable)
    
    protected void setup() {
        System.out.println("[SERVER] Agent Serveur Central démarré");
        
        // Connexion base de données
        connecterDB();
        
        // Comportement: écouter les messages
        addBehaviour(new ReceptionAlerteBehaviour());
        
        logMessage("Serveur démarré");
    }

    /**
     * Représentation interne d'une alerte pour agrégation
     */
    private static class Alert {
        String host;
        String type;
        float value;
        long timestamp;

        Alert(String host, String type, float value, long timestamp) {
            this.host = host;
            this.type = type;
            this.value = value;
            this.timestamp = timestamp;
        }
    }
    
    protected void takeDown() {
        try {
            if (dbConnection != null) dbConnection.close();
        } catch (SQLException e) {
            System.err.println("[SERVER] Erreur fermeture DB: " + e.getMessage());
        }
        logMessage("Serveur arrêté");
    }
    
    /**
     * Comportement: Recevoir messages ACL
     */
    private class ReceptionAlerteBehaviour extends CyclicBehaviour {
        
        public void action() {
            ACLMessage msg = receive();
            
            if (msg != null) {
                // Message reçu
                String content = msg.getContent();
                String convId = msg.getConversationId();
                
                System.out.println("[SERVER] Alerte reçue: " + convId + " - " + content);
                
                // Parser le message
                try {
                    if (convId.equals("anomalie-cpu")) {
                        traiterAnomalieCPU(content);
                    } else if (convId.equals("anomalie-mem")) {
                        traiterAnomalieMem(content);
                    } else if (convId.equals("anomalie-bw")) {
                        traiterAnomalieBW(content);
                    } else if (convId.equals("audit-report")) {
                        traiterAuditReport(content);
                    }
                } catch (Exception e) {
                    System.err.println("[SERVER] Erreur traitement: " + e.getMessage());
                }
                
            } else {
                // Pas de message, bloquer jusqu'au prochain
                block();
            }
        }
    }

    /**
     * Ajouter une alerte en mémoire et évaluer l'incident
     */
    private void addRecentAlert(String type, String host, float value) {
        long now = System.currentTimeMillis();
        recentAlerts.add(new Alert(host, type, value, now));
        pruneOldAlerts();
        evaluateAlerts(type);
    }

    private void pruneOldAlerts() {
        long cutoff = System.currentTimeMillis() - (windowSeconds * 1000L);
        synchronized(recentAlerts) {
            Iterator<Alert> it = recentAlerts.iterator();
            while (it.hasNext()) {
                Alert a = it.next();
                if (a.timestamp < cutoff) it.remove();
            }
        }
    }

    private void evaluateAlerts(String type) {
        // Collect unique hosts reporting this type in window
        List<String> hosts = new ArrayList<String>();
        synchronized(recentAlerts) {
            for (Alert a : recentAlerts) {
                if (a.type.equals(type) && !hosts.contains(a.host)) {
                    hosts.add(a.host);
                }
            }
        }

        int uniqueHosts = hosts.size();
        System.out.println("[SERVER] Aggregation: type=" + type + " hosts_in_window=" + uniqueHosts);

        if (uniqueHosts >= thresholdCollective) {
            // Collective incident
            String incidentId = UUID.randomUUID().toString();
            logMessage("INCIDENT COLLECTIF detected: " + type + " hosts=" + uniqueHosts + " incidentId=" + incidentId);
            System.out.println("[SERVER] INCIDENT COLLECTIF: dispatching kill agents (incidentId=" + incidentId + ")");
            // Dispatch kill agents to all hosts involved
            for (String host : hosts) {
                sendAuditRequest(host, incidentId, type, "kill");
            }
        } else {
            // Individual or small-scale: dispatch audit agents to hosts with gentle corrective actions
            for (String host : hosts) {
                String incidentId = UUID.randomUUID().toString();
                // Decide action based on type: CPU/MEM -> renice, BW -> throttle
                String action = "renice";
                if (type.equalsIgnoreCase("BW") || type.equalsIgnoreCase("bandwidth")) action = "throttle";
                sendAuditRequest(host, incidentId, type, action);
            }
        }
    }

    private void sendAuditRequest(String host, String incidentId, String type, String action) {
        try {
            // Create a mobile audit agent locally and instruct it to move to the target container
            Object[] args = new Object[] { host, incidentId, host, action };
            jade.wrapper.ContainerController cc = getContainerController();
            String agentName = "audit_" + host + "_" + incidentId.substring(0, 6);
            jade.wrapper.AgentController ac = cc.createNewAgent(agentName, "AgentAuditMobile", args);
            ac.start();
            logMessage("Created AgentAuditMobile " + agentName + " for host " + host + " incident=" + incidentId + " type=" + type + " action=" + action);
            System.out.println("[SERVER] AgentAuditMobile created: " + agentName + " to audit " + host + " action=" + action);
        } catch (Exception e) {
            System.err.println("[SERVER] Erreur creation AgentAuditMobile: " + e.getMessage());
        }
    }

    private void traiterAuditReport(String content) {
        // Log the report and persist in DB
        logMessage("AUDIT REPORT RECEIVED: " + content);
        System.out.println("[SERVER] Audit report: " + content);

        if (dbConnection != null) {
            try {
                String sql = "INSERT INTO audits (incident_id, host, report) VALUES (?, ?, ?)";
                PreparedStatement stmt = dbConnection.prepareStatement(sql);
                // Try to extract incident and host from content simple way
                String incident = "";
                String host = "";
                try {
                    if (content.contains("\"incident\":")) {
                        int idx = content.indexOf("\"incident\":");
                        int start = content.indexOf('"', idx + 11) + 1;
                        int end = content.indexOf('"', start);
                        incident = content.substring(start, end);
                    }
                    if (content.contains("\"host\":")) {
                        int idx = content.indexOf("\"host\":");
                        int start = content.indexOf('"', idx + 7) + 1;
                        int end = content.indexOf('"', start);
                        host = content.substring(start, end);
                    }
                } catch (Exception ex) {
                    // ignore parse errors
                }

                stmt.setString(1, incident);
                stmt.setString(2, host);
                stmt.setString(3, content);
                stmt.executeUpdate();
                stmt.close();
            } catch (SQLException e) {
                System.err.println("[SERVER] Erreur INSERT audit: " + e.getMessage());
            }
        }
    }
    
    /**
     * Traiter alerte CPU
     */
    private void traiterAnomalieCPU(String content) {
        try {
            // Parser: HOST:u2|TYPE:CPU|VALUE:95.2|THRESHOLD:80.0|PROCESSES:...
            String[] parts = content.split("\\|");
            String host = parts[0].split(":")[1];
            String type = parts[1].split(":")[1];
            float value = Float.parseFloat(parts[2].split(":")[1]);
            String processes = parts.length > 4 ? parts[4].split(":", 2)[1] : "N/A";
            
            // Insérer dans BD
            insererAnomalie(host, type, value, 0, 0, processes);
            
            System.out.println("[SERVER] Anomalie enregistrée: " + host + " CPU=" + value + "%");
            logMessage("ALERTE: " + host + " CPU=" + value + "%");
            
            // Décision: Si CPU > 90, créer agent mobile (TODO prochaine étape)
            if (value > 90.0) {
                System.out.println("[SERVER] CPU critique! Agent mobile nécessaire (TODO)");
            }
            
        } catch (Exception e) {
            System.err.println("[SERVER] Erreur parsing CPU: " + e.getMessage());
        }
    }
    
    /**
     * Traiter alerte Mémoire
     */
    private void traiterAnomalieMem(String content) {
        try {
            String[] parts = content.split("\\|");
            String host = parts[0].split(":")[1];
            String type = parts[1].split(":")[1];
            float value = Float.parseFloat(parts[2].split(":")[1]);
            
            insererAnomalie(host, type, 0, value, 0, "N/A");
            
            System.out.println("[SERVER] Anomalie enregistrée: " + host + " MEM=" + value + "%");
            logMessage("ALERTE: " + host + " MEM=" + value + "%");
            
        } catch (Exception e) {
            System.err.println("[SERVER] Erreur parsing MEM: " + e.getMessage());
        }
    }

    /**
     * Traiter alerte bande passante
     */
    private void traiterAnomalieBW(String content) {
        try {
            // Parser: HOST:u2|TYPE:BW|VALUE:7.50|THRESHOLD_PERCENT:60.0|LINK_CAP_Mbps:10.0
            String[] parts = content.split("\\|");
            String host = parts[0].split(":")[1];
            String type = parts[1].split(":")[1];
            float value = Float.parseFloat(parts[2].split(":")[1]);

            insererAnomalie(host, type, 0, 0, value, "N/A");

            System.out.println("[SERVER] Anomalie enregistrée: " + host + " BW=" + value + " Mbps");
            logMessage("ALERTE: " + host + " BW=" + value + " Mbps");

            // Décision: si BW critique
            if (value > 0.9 *  linkCapacityEstimate()) {
                System.out.println("[SERVER] Bande passante critique! (TODO agent mobile)");
            }

        } catch (Exception e) {
            System.err.println("[SERVER] Erreur parsing BW: " + e.getMessage());
        }
    }

    /**
     * Estimation de la capacité de lien par défaut (si non connue)
     * Ici on retourne 10.0 Mbps par défaut. Peut être amélioré.
     */
    private float linkCapacityEstimate() {
        return 10.0f;
    }
    
    /**
     * Connexion à la base de données SQLite
     */
    private void connecterDB() {
        try {
            Class.forName("org.sqlite.JDBC");
            dbConnection = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
            System.out.println("[SERVER] Connexion BD: OK");
            // Ensure audits table exists
            try {
                String sqlCreate = "CREATE TABLE IF NOT EXISTS audits (id INTEGER PRIMARY KEY AUTOINCREMENT, incident_id TEXT, host TEXT, report TEXT, created_at DATETIME DEFAULT CURRENT_TIMESTAMP)";
                PreparedStatement ps = dbConnection.prepareStatement(sqlCreate);
                ps.execute();
                ps.close();
            } catch (SQLException e) {
                System.err.println("[SERVER] Erreur creation table audits: " + e.getMessage());
            }
        } catch (Exception e) {
            System.err.println("[SERVER] Erreur connexion BD: " + e.getMessage());
            System.err.println("[SERVER] Continuera sans BD");
        }
    }
    
    /**
     * Insérer anomalie dans la base de données
     */
    private void insererAnomalie(String host, String type, float cpu, float mem, float bw, String proc) {
        if (dbConnection == null) return;
        
        try {
            String sql = "INSERT INTO anomalies (host, type, cpu_usage, mem_usage, bandwidth, processus, status) " +
                         "VALUES (?, ?, ?, ?, ?, ?, ?)";
            
            PreparedStatement stmt = dbConnection.prepareStatement(sql);
            stmt.setString(1, host);
            stmt.setString(2, type);
            stmt.setFloat(3, cpu);
            stmt.setFloat(4, mem);
            stmt.setFloat(5, bw);
            stmt.setString(6, proc);
            stmt.setString(7, "DETECTED");
            
            stmt.executeUpdate();
            stmt.close();
            
        } catch (SQLException e) {
            System.err.println("[SERVER] Erreur INSERT BD: " + e.getMessage());
        }
    }
    
    /**
     * Logger un message
     */
    private void logMessage(String message) {
        try {
            File logFile = new File(logPath);
            FileWriter fw = new FileWriter(logFile, true);
            PrintWriter pw = new PrintWriter(fw);
            
            String timestamp = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss")
                .format(new java.util.Date());
            pw.println("[" + timestamp + "] " + message);
            
            pw.close();
            fw.close();
        } catch (Exception e) {
            // Silencieux
        }
    }
}