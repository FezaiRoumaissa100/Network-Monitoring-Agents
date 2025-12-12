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

/**
 * Agent Serveur Central
 * Reçoit les alertes des agents locaux
 * Stocke dans la base de données
 */
public class AgentServeurCentral extends Agent {
    
    private String dbPath = "/home/rna/TP/database/anomalies.db";
    private String logPath = "/home/rna/TP/logs/server.log";
    private Connection dbConnection;
    
    protected void setup() {
        System.out.println("[SERVER] Agent Serveur Central démarré");
        
        // Connexion base de données
        connecterDB();
        
        // Comportement: écouter les messages
        addBehaviour(new ReceptionAlerteBehaviour());
        
        logMessage("Serveur démarré");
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