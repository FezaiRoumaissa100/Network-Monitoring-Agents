import jade.core.Agent;

public class HelloAgent extends Agent {
    protected void setup() {
        System.out.println("╔═══════════════════════════════════════╗");
        System.out.println("║  ✅ Agent démarré avec succès!       ║");
        System.out.println("╚═══════════════════════════════════════╝");
        System.out.println("📌 Nom local: " + getLocalName());
        System.out.println("📌 AID complet: " + getAID().getName());
        System.out.println("📌 Adresse: " + getAID().getAddressesArray()[0]);
        System.out.println("✨ Je suis vivant sur la plateforme JADE!");
    }
    
    protected void takeDown() {
        System.out.println("👋 Agent " + getLocalName() + " se termine...");
    }
}