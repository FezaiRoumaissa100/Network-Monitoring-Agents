import jade.core.Agent;
import jade.core.behaviours.TickerBehaviour;
import jade.lang.acl.ACLMessage;
import jade.core.AID;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;

/**
 * Agent Local - Surveillance CPU/RAM/Réseau
 * Installé sur chaque nœud (u1, u2, u3)
 * Détecte les anomalies et envoie des alertes au serveur
 */
public class AgentLocal extends Agent {
    
    // Configuration
    private String hostId;
    private float thresholdCpu = 80.0f;
    private float thresholdMem = 80.0f;
    private float thresholdBwPercent = 60.0f;
    private float linkCapacityMbps = 10.0f;
    private int intervalMs = 5000;
    private String scriptPath = "/home/rna/TP/scripts/monitor.py";
    private String logPath = "/home/rna/TP/logs/";
    private AID serverAgent;
    
    /**
     * Initialisation de l'agent
     */
    protected void setup() {
        Object[] args = getArguments();
        if (args != null && args.length > 0) {
            hostId = (String) args[0];
            if (args.length > 1) thresholdCpu = Float.parseFloat((String) args[1]);
            if (args.length > 2) thresholdMem = Float.parseFloat((String) args[2]);
            if (args.length > 3) thresholdBwPercent = Float.parseFloat((String) args[3]);
            if (args.length > 4) linkCapacityMbps = Float.parseFloat((String) args[4]);
        } else {
            hostId = "unknown";
        }
        
        serverAgent = new AID("server-agent", AID.ISLOCALNAME);
        
        System.out.println("[" + hostId + "] Agent Local démarré - Seuils CPU:" + thresholdCpu + "% MEM:" + thresholdMem + "%");
        logMessage("Agent démarré");
        
    addBehaviour(new SurveillanceBehaviour(this, intervalMs));
    }
    
    protected void takeDown() {
        logMessage("Agent arrêté");
    }
    
    /**
     * Comportement cyclique de surveillance
     */
    private class SurveillanceBehaviour extends TickerBehaviour {
        
        public SurveillanceBehaviour(Agent a, long period) {
            super(a, period);
        }
        
        protected void onTick() {
            try {
                float cpuUsage = mesureCPU();
                float memUsage = mesurerMemoire();
                
                // Mesure bande passante (en Mbps)
                try {
                    float bwMbps = mesurerBandePassante();
                    if (bwMbps > (linkCapacityMbps * thresholdBwPercent / 100.0f)) {
                        detecterAnomalieBW(bwMbps);
                    }
                } catch (Exception e) {
                    System.err.println("[" + hostId + "] Erreur mesure BW: " + e.getMessage());
                }
                
                // Vérifier anomalie CPU
                if (cpuUsage > thresholdCpu) {
                    detecterAnomalieCPU(cpuUsage);
                }
                
                // Vérifier anomalie Mémoire
                if (memUsage > thresholdMem) {
                    detecterAnomalieMem(memUsage);
                }
                
            } catch (Exception e) {
                System.err.println("[" + hostId + "] Erreur: " + e.getMessage());
            }
        }
    }
    
    /**
     * Mesurer l'utilisation CPU
     */
    private float mesureCPU() throws Exception {
        String cmd = "python3 " + scriptPath + " cpu";
        String result = executerCommande(cmd);
        return Float.parseFloat(result.trim());
    }
    
    /**
     * Mesurer l'utilisation Mémoire
     */
    private float mesurerMemoire() throws Exception {
        String cmd = "python3 " + scriptPath + " memory";
        String result = executerCommande(cmd);
        return Float.parseFloat(result.trim());
    }

    /**
     * Mesurer la bande passante (total tx+rx) en Mbps en appelant monitor.py
     */
    private float mesurerBandePassante() throws Exception {
        String cmd = "python3 " + scriptPath + " bandwidth 1";
        String result = executerCommande(cmd);

        // result is JSON like {"tx_mbps":0.0,"rx_mbps":0.0,"total_mbps":0.0}
        float total = 0.0f;
        try {
            if (result.contains("total_mbps")) {
                int idx = result.indexOf("total_mbps");
                int colon = result.indexOf(":", idx);
                int comma = result.indexOf(",", colon);
                if (comma == -1) comma = result.indexOf("}", colon);
                String numStr = result.substring(colon + 1, comma).replaceAll("[^0-9\\.\\-]", "");
                total = Float.parseFloat(numStr);
            } else {
                // Fallback: try to parse the whole result as a number
                total = Float.parseFloat(result.trim());
            }
        } catch (Exception e) {
            throw new Exception("Erreur parsing bandwidth result: " + result);
        }

        return total;
    }
    
    /**
     * Détecter anomalie CPU
     */
    private void detecterAnomalieCPU(float cpuUsage) {
        try {
            // Récupérer les processus gourmands
            String cmd = "python3 " + scriptPath + " processes 5";
            String jsonResult = executerCommande(cmd);
            
            String processInfo = "N/A";
            if (jsonResult.contains("pid")) {
                processInfo = jsonResult.substring(0, Math.min(200, jsonResult.length()));
            }
            
            // Créer message ACL
            ACLMessage msg = new ACLMessage(ACLMessage.INFORM);
            msg.addReceiver(serverAgent);
            msg.setConversationId("anomalie-cpu");
            
            String content = String.format(
                "HOST:%s|TYPE:CPU|VALUE:%.2f|THRESHOLD:%.2f|PROCESSES:%s",
                hostId, cpuUsage, thresholdCpu, processInfo
            );
            msg.setContent(content);
            
            send(msg);
            System.out.println("[" + hostId + "] ALERTE CPU: " + cpuUsage + "% - Alerte envoyée");
            logMessage("ALERTE CPU: " + cpuUsage + "%");
            
        } catch (Exception e) {
            System.err.println("[" + hostId + "] Erreur anomalie CPU: " + e.getMessage());
        }
    }
    
    /**
     * Détecter anomalie Mémoire
     */
    private void detecterAnomalieMem(float memUsage) {
        try {
            ACLMessage msg = new ACLMessage(ACLMessage.INFORM);
            msg.addReceiver(serverAgent);
            msg.setConversationId("anomalie-mem");
            
            String content = String.format(
                "HOST:%s|TYPE:MEMORY|VALUE:%.2f|THRESHOLD:%.2f",
                hostId, memUsage, thresholdMem
            );
            msg.setContent(content);
            
            send(msg);
            System.out.println("[" + hostId + "] ALERTE MEM: " + memUsage + "% - Alerte envoyée");
            logMessage("ALERTE MEM: " + memUsage + "%");
            
        } catch (Exception e) {
            System.err.println("[" + hostId + "] Erreur anomalie MEM: " + e.getMessage());
        }
    }

    /**
     * Détecter anomalie bande passante
     */
    private void detecterAnomalieBW(float bwMbps) {
        try {
            ACLMessage msg = new ACLMessage(ACLMessage.INFORM);
            msg.addReceiver(serverAgent);
            msg.setConversationId("anomalie-bw");

            String content = String.format(
                "HOST:%s|TYPE:BW|VALUE:%.2f|THRESHOLD_PERCENT:%.2f|LINK_CAP_Mbps:%.2f",
                hostId, bwMbps, thresholdBwPercent, linkCapacityMbps
            );
            msg.setContent(content);

            send(msg);
            System.out.println("[" + hostId + "] ALERTE BW: " + bwMbps + " Mbps - Alerte envoyée");
            logMessage("ALERTE BW: " + bwMbps + " Mbps");

        } catch (Exception e) {
            System.err.println("[" + hostId + "] Erreur anomalie BW: " + e.getMessage());
        }
    }
    
    /**
     * Exécuter une commande système et récupérer stdout
     */
    private String executerCommande(String commande) throws Exception {
        Process process = Runtime.getRuntime().exec(commande);
        BufferedReader reader = new BufferedReader(
            new InputStreamReader(process.getInputStream())
        );
        
        StringBuilder output = new StringBuilder();
        String ligne;
        while ((ligne = reader.readLine()) != null) {
            output.append(ligne).append("\n");
        }
        
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            throw new Exception("Commande échouée: " + commande);
        }
        
        return output.toString().trim();
    }
    
    /**
     * Logger un message dans un fichier
     */
    private void logMessage(String message) {
        try {
            File logDir = new File(logPath);
            if (!logDir.exists()) {
                logDir.mkdirs();
            }
            
            File logFile = new File(logPath + hostId + ".log");
            FileWriter fw = new FileWriter(logFile, true);
            PrintWriter pw = new PrintWriter(fw);
            
            String timestamp = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss")
                .format(new java.util.Date());
            pw.println("[" + timestamp + "] " + message);
            
            pw.close();
            fw.close();
        } catch (Exception e) {
            // Silencieux - erreur log non critique
        }
    }

    // MessageReceptionBehaviour removed: audits are now performed by mobile agents dispatched by the server.
}

