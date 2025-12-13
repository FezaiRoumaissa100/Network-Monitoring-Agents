import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.lang.acl.ACLMessage;
import jade.core.AID;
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

/**
 * Agent Serveur Central
 * Reçoit les alertes des agents locaux
 * Agrège les incidents
 * Dispatche les agents mobiles
 */
public class AgentServeurCentral extends Agent {
    
    private String dbPath = "/home/rna/TP/database/anomalies.db";
    private String logPath = "/home/rna/TP/logs/server.log";
    private Connection dbConnection;
    
    // Aggregation / incident detection
    private final List<Alert> recentAlerts = Collections.synchronizedList(new ArrayList<Alert>());
    private int windowSeconds = 60;
    private int thresholdCollective = 3;
    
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
    
    protected void setup() {
        System.out.println("[SERVER] Agent Serveur Central demarre");
        connecterDB();
        addBehaviour(new ReceptionAlerteBehaviour());
        logMessage("Serveur demarre");
    }
    
    protected void takeDown() {
        try {
            if (dbConnection != null) dbConnection.close();
        } catch (SQLException e) {
            System.err.println("[SERVER] Erreur fermeture DB: " + e.getMessage());
        }
        logMessage("Serveur arrete");
    }
    
    /**
     * Comportement: Recevoir messages ACL
     */
    private class ReceptionAlerteBehaviour extends CyclicBehaviour {
        
        public void action() {
            ACLMessage msg = receive();
            
            if (msg != null) {
                String content = msg.getContent();
                String convId = msg.getConversationId();
                
                System.out.println("[SERVER] Message recu: " + convId);
                
                try {
                    if (convId.equals("anomalie-cpu")) {
                        traiterAnomalieCPU(content);
                    } else if (convId.equals("anomalie-mem")) {
                        traiterAnomalieMem(content);
                    } else if (convId.equals("anomalie-bw")) {
                        traiterAnomalieBW(content);
                    } else if (convId.equals("audit-report")) {
                        traiterAuditReport(content);
                    } else if (convId.equals("action-report")) {
                        traiterActionReport(content);
                    }
                } catch (Exception e) {
                    System.err.println("[SERVER] Erreur traitement: " + e.getMessage());
                    e.printStackTrace();
                }
                
            } else {
                block();
            }
        }
    }

    /**
     * Traiter alerte CPU
     */
    private void traiterAnomalieCPU(String content) {
        try {
            String[] parts = content.split("\\|");
            String host = parts[0].split(":")[1];
            String type = parts[1].split(":")[1];
            float value = Float.parseFloat(parts[2].split(":")[1]);
            String processes = parts.length > 4 ? parts[4].split(":", 2)[1] : "N/A";
            
            insererAnomalie(host, type, value, 0, 0, processes);
            addRecentAlert(type, host, value);
            
            System.out.println("[SERVER] Anomalie CPU: " + host + " = " + value + "%");
            logMessage("ALERTE CPU: " + host + " = " + value + "%");
            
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
            addRecentAlert(type, host, value);
            
            System.out.println("[SERVER] Anomalie MEM: " + host + " = " + value + "%");
            logMessage("ALERTE MEM: " + host + " = " + value + "%");
            
        } catch (Exception e) {
            System.err.println("[SERVER] Erreur parsing MEM: " + e.getMessage());
        }
    }

    /**
     * Traiter alerte bande passante
     */
    private void traiterAnomalieBW(String content) {
        try {
            String[] parts = content.split("\\|");
            String host = parts[0].split(":")[1];
            String type = parts[1].split(":")[1];
            float value = Float.parseFloat(parts[2].split(":")[1]);

            insererAnomalie(host, type, 0, 0, value, "N/A");
            addRecentAlert(type, host, value);

            System.out.println("[SERVER] Anomalie BW: " + host + " = " + value + " Mbps");
            logMessage("ALERTE BW: " + host + " = " + value + " Mbps");

        } catch (Exception e) {
            System.err.println("[SERVER] Erreur parsing BW: " + e.getMessage());
        }
    }

    /**
     * Traiter rapport d'audit
     */
    private void traiterAuditReport(String content) {
        logMessage("AUDIT REPORT: " + content);
        System.out.println("[SERVER] Audit recu");

        if (dbConnection != null) {
            try {
                String incident = "";
                String host = "";
                
                if (content.contains("\"incident\":")) {
                    int idx = content.indexOf("\"incident\":");
                    int start = content.indexOf('"', idx + 11) + 1;
                    int end = content.indexOf('"', start);
                    if (end > start) incident = content.substring(start, end);
                }
                
                if (content.contains("\"host\":")) {
                    int idx = content.indexOf("\"host\":");
                    int start = content.indexOf('"', idx + 7) + 1;
                    int end = content.indexOf('"', start);
                    if (end > start) host = content.substring(start, end);
                }

                String sql = "INSERT INTO audits (incident_id, host, report) VALUES (?, ?, ?)";
                PreparedStatement stmt = dbConnection.prepareStatement(sql);
                stmt.setString(1, incident);
                stmt.setString(2, host);
                stmt.setString(3, content);
                stmt.executeUpdate();
                stmt.close();
                
                System.out.println("[SERVER] Audit persiste en BD: " + host);
                
            } catch (SQLException e) {
                System.err.println("[SERVER] Erreur INSERT audit: " + e.getMessage());
            }
        }
    }

    /**
     * Traiter rapport d'action corrective
     */
    private void traiterActionReport(String content) {
        logMessage("ACTION REPORT: " + content);
        System.out.println("[SERVER] Action executee: " + content);
        
        if (dbConnection != null && content.contains("INCIDENT:")) {
            try {
                int start = content.indexOf("INCIDENT:") + 9;
                int end = content.indexOf("|", start);
                if (end == -1) end = content.length();
                String incidentId = content.substring(start, end);
                
                String sql = "UPDATE anomalies SET status = 'RESOLVED' WHERE id IN " +
                             "(SELECT id FROM anomalies WHERE timestamp > datetime('now', '-2 minutes'))";
                PreparedStatement stmt = dbConnection.prepareStatement(sql);
                int rows = stmt.executeUpdate();
                stmt.close();
                
                if (rows > 0) {
                    logMessage("Anomalies marquees RESOLVED: " + rows + " lignes");
                }
            } catch (Exception e) {
                System.err.println("[SERVER] Erreur UPDATE status: " + e.getMessage());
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

    /**
     * Supprimer les alertes hors de la fenêtre temporelle
     */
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

    /**
     * Évaluer les alertes et classifier l'incident
     */
    private void evaluateAlerts(String type) {
        List<String> hosts = new ArrayList<String>();
        synchronized(recentAlerts) {
            for (Alert a : recentAlerts) {
                if (a.type.equals(type) && !hosts.contains(a.host)) {
                    hosts.add(a.host);
                }
            }
        }

        int uniqueHosts = hosts.size();
        System.out.println("[SERVER] Aggregation: type=" + type + " | hosts=" + uniqueHosts + "/" + thresholdCollective);

        if (uniqueHosts >= thresholdCollective) {
            String incidentId = UUID.randomUUID().toString();
            logMessage("INCIDENT COLLECTIF: " + type + " | hosts=" + uniqueHosts + " | id=" + incidentId);
            System.out.println("[SERVER] INCIDENT COLLECTIF detecte - Action KILL sur tous les hosts");
            
            for (String host : hosts) {
                sendAuditRequest(host, incidentId, type, "kill");
            }
            
        } else {
            System.out.println("[SERVER] Incident individuel - Actions douces");
            
            for (String host : hosts) {
                String incidentId = UUID.randomUUID().toString();
                String action = "renice";
                if (type.equalsIgnoreCase("BW") || type.equalsIgnoreCase("bandwidth")) {
                    action = "throttle";
                }
                sendAuditRequest(host, incidentId, type, action);
            }
        }
    }

    /**
     * Créer et envoyer un agent mobile d'audit
     */
    private void sendAuditRequest(String host, String incidentId, String type, String action) {
    try {
        // Construire le nom correct du container
        String containerName = "Container-1";  // ← CHANGEMENT ICI
        // u2 → Container-1@10.0.0.2
        // u1 → Container-1@10.0.0.1
        // u3 → Container-1@10.0.0.3
        
        Object[] args = new Object[] { containerName, incidentId, host, action };
        //                              ↑ Nom correct du container maintenant
        
        jade.wrapper.ContainerController cc = getContainerController();
        String agentName = "audit_" + host + "_" + System.currentTimeMillis();
        jade.wrapper.AgentController ac = cc.createNewAgent(agentName, "AgentAuditMobile", args);
        ac.start();
        
        logMessage("AgentMobile cree: " + agentName + " | container=" + containerName + " | action=" + action);
        System.out.println("[SERVER] AgentMobile lance: " + agentName + " vers " + containerName + " (action: " + action + ")");
        
    } catch (Exception e) {
        System.err.println("[SERVER] Erreur creation AgentMobile: " + e.getMessage());
        e.printStackTrace();
    }
}
    
    /**
     * Connexion à la base de données SQLite
     */
    private void connecterDB() {
        try {
            Class.forName("org.sqlite.JDBC");
            dbConnection = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
            System.out.println("[SERVER] Connexion BD: OK");
            
            String sqlCreate = "CREATE TABLE IF NOT EXISTS audits (" +
                              "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                              "incident_id TEXT, " +
                              "host TEXT, " +
                              "report TEXT, " +
                              "created_at DATETIME DEFAULT CURRENT_TIMESTAMP)";
            PreparedStatement ps = dbConnection.prepareStatement(sqlCreate);
            ps.execute();
            ps.close();
            System.out.println("[SERVER] Table audits: OK");
            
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
            System.err.println("[SERVER] Erreur INSERT anomalie: " + e.getMessage());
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