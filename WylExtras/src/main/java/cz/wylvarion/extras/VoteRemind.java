package cz.wylvarion.extras;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Připomínka hlasování: kdo nehlasoval aspoň X hodin (výchozí 2 h = cooldown stránek),
 * tomu to každých N minut připomene v chatu. Hlasy se berou přímo z Votifieru
 * (VotifierEvent přes reflexi, takže plugin nepotřebuje Votifier ke kompilaci).
 */
public class VoteRemind implements Listener {
    private final WylExtras pl;
    private final Map<String, Long> lastRemind = new HashMap<>();
    private int taskId = -1;
    private boolean hooked = false;

    public VoteRemind(WylExtras pl) { this.pl = pl; }

    @SuppressWarnings("unchecked")
    public void start() {
        stop();
        if (!hooked) try {
            Class<? extends Event> cls = (Class<? extends Event>) Class.forName("com.vexsoftware.votifier.model.VotifierEvent");
            Bukkit.getPluginManager().registerEvent(cls, this, EventPriority.MONITOR, (l, ev) -> {
                if (!cls.isInstance(ev)) return;
                try {
                    Object vote = ev.getClass().getMethod("getVote").invoke(ev);
                    String name = (String) vote.getClass().getMethod("getUsername").invoke(vote);
                    if (name != null && !name.isBlank()) markVoted(name);
                } catch (Exception ignored) { }
            }, pl, true);
            hooked = true;
        } catch (ClassNotFoundException e) {
            pl.getLogger().warning("VoteRemind: Votifier nenalezen, připomínka hlasování vypnutá.");
            return;
        }
        if (!pl.getConfig().getBoolean("vote-remind.enabled", true)) return;
        taskId = Bukkit.getScheduler().runTaskTimer(pl, this::tick, 20L * 60, 20L * 60).getTaskId();
    }

    public void stop() {
        if (taskId != -1) Bukkit.getScheduler().cancelTask(taskId);
        taskId = -1;
    }

    private void markVoted(String name) {
        String k = name.toLowerCase(Locale.ROOT);
        pl.data().set("vote-last." + k, System.currentTimeMillis());
        lastRemind.remove(k);
    }

    private void tick() {
        long now = System.currentTimeMillis();
        long cooldown = (long) (pl.getConfig().getDouble("vote-remind.hours", 2.0) * 3600_000L);
        long every = Math.max(1, pl.getConfig().getInt("vote-remind.minutes", 10)) * 60_000L;
        String text = pl.getConfig().getString("vote-remind.message",
                "<#5BC8FF>🗳 Můžeš znovu <b>hlasovat</b> za server! <white><u>Klikni sem</u></white> <gray>nebo napiš <white>/vote</white> – za hlasy jsou odměny.");
        Component msg = pl.msg(text)
                .clickEvent(ClickEvent.runCommand("/vote"))
                .hoverEvent(HoverEvent.showText(Component.text("/vote")));
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getTicksLived() < 20 * 120) continue; // čerstvě připojeným chvíli klid
            String k = p.getName().toLowerCase(Locale.ROOT);
            long last = pl.data().getLong("vote-last." + k, 0L);
            if (now - last < cooldown) continue;
            Long lr = lastRemind.get(k);
            if (lr != null && now - lr < every) continue;
            lastRemind.put(k, now);
            p.sendMessage(msg);
        }
    }
}
