package ru.nik51.patpat.plugin.api.event;
// Jen pro překlad – skutečnou třídu dodává PatPatPlugin.
public class PatPacketReceiveEvent extends org.bukkit.event.Event implements org.bukkit.event.Cancellable {
    private static final org.bukkit.event.HandlerList HANDLERS = new org.bukkit.event.HandlerList();
    public org.bukkit.entity.Player getWhoPatted() { return null; }
    public org.bukkit.entity.LivingEntity getPattedEntity() { return null; }
    public boolean isCancelled() { return false; }
    public void setCancelled(boolean c) { }
    public org.bukkit.event.HandlerList getHandlers() { return HANDLERS; }
    public static org.bukkit.event.HandlerList getHandlerList() { return HANDLERS; }
}
