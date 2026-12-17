package com.soares.soaresszr;

import android.app.Notification;
import android.app.Person;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.os.PowerManager;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Resposta automática do WhatsApp quando o chefe está ausente.
 * Só conversas individuais, sempre se identificando como assistente,
 * com limite por contato para nunca virar spam ou loop com outro robô.
 */
class AutoResposta {
    static final String PREFS = "goat_auto";
    static final String MARCA = "🤖";
    static final String PREFIXO = "🤖 GOAT, assistente pessoal do Renato!! ";
    static final String INVIS = "\u2063";   // marca invisível: só o GOAT sabe que a mensagem foi dele
    static final Set<String> APPS = new HashSet<>(Arrays.asList("com.whatsapp", "com.whatsapp.w4b"));
    static final long ESPERA = 7000;            // junta mensagens seguidas antes de responder
    static final int MAX_CONTATO_HORA = 6, MAX_TOTAL_HORA = 40;
    static final long TELA_MIN = 10 * 60_000L;  // "tela desligada há mais de 10 min"
    static volatile long telaDesligouEm = 0;

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final Map<String, Runnable> agendados = new HashMap<>();
    static final Map<String, Notification.Action> ACOES = new HashMap<>();
    private static final Map<String, Pendente> ultimos = new HashMap<>();

    static class Pendente { String nome; Notification.Action acao; List<String[]> hist; String ultimo; String tipo = ""; boolean urgente; }

    static volatile String ultimoErro = "";

    static void diag(Context ctx, String txt) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray a = new JSONArray(sp.getString("diag", "[]"));
            a.put(new JSONObject().put("t", System.currentTimeMillis()).put("m", txt));
            JSONArray k = new JSONArray();
            for (int i = Math.max(0, a.length() - 30); i < a.length(); i++) k.put(a.get(i));
            sp.edit().putString("diag", k.toString()).apply();
        } catch (Exception ignored) {}
    }

    static boolean ausenteAgora(Context ctx, SharedPreferences sp) {
        if (!sp.getBoolean("ativo", false)) return false;
        if (sp.getBoolean("ausente", false)) return true;
        if ("tela".equals(sp.getString("quando", "manual"))) {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            boolean ligada = pm != null && pm.isInteractive();
            return !ligada && telaDesligouEm > 0 && System.currentTimeMillis() - telaDesligouEm > TELA_MIN;
        }
        return false;
    }

    static void talvez(Context ctx, StatusBarNotification sbn, Notification.Action acao) {
        try {
            if (!APPS.contains(sbn.getPackageName())) return;
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            if (!sp.getBoolean("ativo", false)) return;
            Notification n = sbn.getNotification();
            Bundle ex = n.extras;
            String titulo = s(ex.getCharSequence(Notification.EXTRA_TITLE)).replaceAll("\\s*\\(\\d+ [^)]*\\)$", "");
            if (acao != null && !titulo.isEmpty()) synchronized (ACOES) { ACOES.put(titulo, acao); }
            if (acao == null) { if (!titulo.isEmpty() && !titulo.equalsIgnoreCase("WhatsApp")) diag(ctx, titulo + ": notificação sem a opção Responder"); return; }
            if (!ausenteAgora(ctx, sp)) { diag(ctx, titulo + ": não respondi, modo ausente desligado"); return; }
            if (sp.getBoolean("ausente", false) && sbn.getPostTime() < sp.getLong("desde", 0)) return;
            String conv = s(ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE));
            boolean grupo;
            if (ex.containsKey(Notification.EXTRA_IS_GROUP_CONVERSATION)) grupo = ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false);
            else grupo = (!conv.isEmpty() && !conv.equals(titulo) && !titulo.startsWith(conv)) || titulo.contains(" @ ");
            if (grupo) { diag(ctx, (conv.isEmpty() ? titulo : conv) + ": grupo, não respondo"); return; }
            if (titulo.isEmpty() || titulo.equalsIgnoreCase("WhatsApp") || titulo.equalsIgnoreCase("Você") || titulo.equalsIgnoreCase("WhatsApp Business")) return;

            String eu = s(ex.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME));
            if (eu.isEmpty() && Build.VERSION.SDK_INT >= 28) {
                Object p = ex.get(Notification.EXTRA_MESSAGING_PERSON);
                if (p instanceof Person && ((Person) p).getName() != null) eu = ((Person) p).getName().toString();
            }
            List<String[]> hist = new ArrayList<>();
            Parcelable[] msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (msgs != null) for (Parcelable p : msgs) {
                if (!(p instanceof Bundle)) continue;
                Bundle b = (Bundle) p;
                String tx = s(b.getCharSequence("text"));
                CharSequence snd = b.getCharSequence("sender");
                if (snd == null && Build.VERSION.SDK_INT >= 28) {
                    Object pp = b.get("sender_person");
                    if (pp instanceof Person && ((Person) pp).getName() != null) snd = ((Person) pp).getName();
                }
                String quem = snd == null ? "" : snd.toString();
                if (!eu.isEmpty() && quem.equals(eu)) quem = "";
                if (!tx.isEmpty()) hist.add(new String[]{quem, tx});
            }
            if (hist.isEmpty()) {
                String tx = s(ex.getCharSequence(Notification.EXTRA_TEXT));
                if (tx.isEmpty()) return;
                hist.add(new String[]{titulo, tx});
            }
            String[] ult = hist.get(hist.size() - 1);
            if (ult[1].startsWith(MARCA) || ult[1].contains(INVIS) || (ult[0].isEmpty() && hist.size() > 1 && msgs != null)) return; // a última fala foi nossa
            if (ult[1].equals(sp.getString("visto:" + titulo, null))) return; // já respondida

            Pendente pd = new Pendente();
            // mensagem urgente: avisa o chefe na hora, mesmo que o contato não esteja na lista
            boolean urgente = URGENTE.matcher(norm(ult[1])).find();
            if (urgente) alertar(ctx, titulo, ult[1]);
            // lista de contatos
            String tipo = tipoContato(sp, titulo);
            if ("bloq".equals(tipo)) { diag(ctx, titulo + ": está em Não responder"); return; }
            if ("lista".equals(sp.getString("filtro", "todos")) && tipo.isEmpty()) { diag(ctx, titulo + ": fora da sua lista de contatos, não respondi"); return; }
            pd.nome = titulo; pd.acao = acao; pd.hist = hist; pd.ultimo = ult[1]; pd.tipo = tipo; pd.urgente = urgente;
            final Context app = ctx.getApplicationContext();
            final String nome = titulo;
            synchronized (agendados) {
                ultimos.put(nome, pd);
                Runnable antigo = agendados.remove(nome);
                if (antigo != null) H.removeCallbacks(antigo);
                Runnable r = () -> {
                    synchronized (agendados) { agendados.remove(nome); }
                    new Thread(() -> responder(app, nome)).start();
                };
                agendados.put(nome, r);
                H.postDelayed(r, ESPERA);
                diag(ctx, nome + ": mensagem recebida, respondendo em instantes…");
            }
        } catch (Exception ignored) {}
    }

    private static void responder(Context ctx, String nome) {
        try {
            Pendente pd;
            synchronized (agendados) { pd = ultimos.remove(nome); }
            if (pd == null) return;
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            if (!ausenteAgora(ctx, sp)) { diag(ctx, nome + ": modo ausente desligou antes de responder"); return; }
            if (pd.ultimo.equals(sp.getString("visto:" + nome, null))) return;
            long agora = System.currentTimeMillis(), desde = sp.getLong("desde", 0);
            JSONArray log = new JSONArray(sp.getString("log", "[]"));
            int doContato = 0, total = 0;
            boolean primeira = true;
            for (int i = 0; i < log.length(); i++) {
                JSONObject o = log.getJSONObject(i);
                long t = o.optLong("t");
                boolean mesmo = nome.equals(o.optString("nome"));
                if (agora - t < 3600_000L) { total++; if (mesmo) doContato++; }
                if (mesmo && t >= desde && agora - t < 6 * 3600_000L) primeira = false;
            }
            if (doContato >= MAX_CONTATO_HORA || total >= MAX_TOTAL_HORA) { diag(ctx, nome + ": limite de respostas por hora atingido"); return; }

            String resp = gerar(sp, nome, pd.hist, primeira, pd.tipo, pd.urgente);
            if (resp == null) {
                diag(ctx, nome + ": a IA não respondeu (" + ultimoErro + ")");
                if (!primeira) return;
                resp = "Oi! 👋 O Renato está ausente no momento. Qual era o assunto? Posso deixar um recado pra ele.";
            }
            // agenda: a IA pode marcar compromisso com a tag [[AGENDA: ISO|minutos|título]]
            java.util.regex.Matcher mt = java.util.regex.Pattern.compile("\\[\\[\\s*AGENDA\\s*:\\s*([^\\]]*)\\]\\]", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(resp);
            String problema = null;
            while (mt.find()) { String r2 = marcar(ctx, sp, nome, mt.group(1)); if (r2 != null) problema = r2; }
            resp = resp.replaceAll("\\[\\[[^\\]]*\\]\\]", "").replaceAll("\\s{2,}", " ").trim();
            if (problema != null) resp = problema;
            if (resp.isEmpty()) resp = "Combinado! 👍";
            // apresentação só na primeira mensagem da conversa; depois, conversa normal
            String envio = (primeira ? PREFIXO : "") + resp + INVIS;
            try { enviar(ctx, pd.acao, envio); }
            catch (Exception e) { diag(ctx, nome + ": o WhatsApp recusou a resposta (" + e.getMessage() + ")"); return; }
            diag(ctx, nome + ": respondido ✓");

            JSONObject o = new JSONObject();
            o.put("t", agora); o.put("nome", nome); o.put("urg", pd.urgente); o.put("msg", cut(pd.ultimo, 200)); o.put("resp", resp);
            log.put(o);
            JSONArray keep = new JSONArray();
            for (int i = Math.max(0, log.length() - 60); i < log.length(); i++) keep.put(log.get(i));
            sp.edit().putString("visto:" + nome, pd.ultimo).putString("log", keep.toString()).apply();
        } catch (Exception e) { diag(ctx, nome + ": erro " + e); }
    }

    static void enviar(Context ctx, Notification.Action a, String texto) throws Exception {
        RemoteInput[] ris = a.getRemoteInputs();
        Intent fill = new Intent();
        Bundle b = new Bundle();
        for (RemoteInput ri : ris) b.putCharSequence(ri.getResultKey(), texto);
        RemoteInput.addResultsToIntent(ris, fill, b);
        a.actionIntent.send(ctx, 0, fill);
    }

    static String teste(SharedPreferences sp) {
        List<String[]> h = new ArrayList<>();
        h.add(new String[]{"Maria", "oi, tudo bem?"});
        String r = gerar(sp, "Maria", h, true, "", false);
        return r == null ? "ERRO: " + ultimoErro : PREFIXO + r.replaceAll("\\[\\[[^\\]]*\\]\\]", "").trim();
    }

    private static String gerar(SharedPreferences sp, String nome, List<String[]> hist, boolean primeira, String tipo, boolean urgente) {
        StringBuilder conv = new StringBuilder();
        for (int i = Math.max(0, hist.size() - 8); i < hist.size(); i++) {
            String[] h = hist.get(i);
            boolean nosso = h[1].startsWith(MARCA) || h[1].contains(INVIS);
            String quem = h[0].isEmpty() ? (nosso ? "GOAT (assistente)" : "Renato") : h[0];
            String tx = (nosso ? h[1].replaceFirst("^🤖\\s*GOAT[^!:]{0,40}[!:]+\\s*", "") : h[1]).replace(INVIS, "");
            conv.append(quem).append(": ").append(tx).append('\n');
        }
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("EEEE, dd/MM/yyyy HH:mm", new java.util.Locale("pt", "BR"));
        String agoraTxt = fmt.format(new java.util.Date());
        StringBuilder ocup = new StringBuilder();
        try {
            JSONArray oc = ocupadoTodos(sp);
            java.text.SimpleDateFormat f2 = new java.text.SimpleDateFormat("EEE dd/MM HH:mm", new java.util.Locale("pt", "BR"));
            for (int i = 0; i < oc.length() && i < 25; i++) {
                JSONObject o = oc.getJSONObject(i);
                long t = o.optLong("t");
                if (t < System.currentTimeMillis()) continue;
                ocup.append(f2.format(new java.util.Date(t))).append(" (").append(o.optInt("min", 60)).append(" min); ");
            }
        } catch (Exception ignored) {}
        String sys = "Você é o GOAT, o assistente pessoal do Renato Soares, cuidando do WhatsApp dele enquanto ele está ausente. Agora é " + agoraTxt + " (horário de Brasília). "
                + "PERSONALIDADE: simpático, caloroso, educado e prestativo com TODO MUNDO, como uma secretária gente boa. "
                + "COMO ESCREVER: português do Brasil natural de WhatsApp, curto (1 a 3 frases), chamando a pessoa pelo primeiro nome. No máximo 1 emoji quando combinar. Varie as frases. "
                + "Acompanhe o jeito da pessoa: descontraído com quem escreve solto, mais formal com quem escreve formal. "
                + "A CONVERSA: na primeira mensagem você já foi apresentado automaticamente como assistente do Renato; NÃO se apresente de novo e não repita que é assistente nas mensagens seguintes. "
                + "Seu objetivo é entender o assunto e ajudar: responda o que der, anote recados para o Renato e, quando a pessoa quiser falar com ele, marcar reunião, visita, ligação ou compromisso, você pode agendar. "
                + "AGENDAR: combine o dia e o horário com a pessoa (pergunte se ela não disser). O Renato só atende " + expTxt(sp) + ": ofereça e aceite apenas horários dentro disso. "
                + "Horários em que ele JÁ está ocupado: " + (ocup.length() == 0 ? "nenhum registrado" : ocup.toString())
                + " Não marque nesses horários nem em cima deles (sugira outro) e nunca conte à pessoa o que o Renato tem nos outros horários, só diga que ele já tem compromisso. "
                + ("auto".equals(sp.getString("agendaModo", "aprovar"))
                    ? "Quando o dia e a hora estiverem combinados, confirme para a pessoa (ex.: \"Fechado! Marquei sexta, 14h, com o Renato 👍\") "
                    : "Quando o dia e a hora estiverem combinados, NÃO diga que está confirmado: diga que vai confirmar com o Renato e avisa em seguida (ex.: \"Anotei sexta às 14h! Vou confirmar com o Renato e já te aviso 👍\") ")
                + "e coloque NO FINAL da sua resposta a etiqueta [[AGENDA: AAAA-MM-DDTHH:MM|duração em minutos|título curto]], por exemplo [[AGENDA: 2026-12-19T14:00|60|Reunião com Maria]]. A etiqueta é escondida da pessoa. Use uma etiqueta só por compromisso combinado. "
                + "REGRAS QUE NUNCA MUDAM: você NÃO é o Renato e nunca finge ser ele; não fale de dinheiro, pagamentos, preços ou empréstimos (diga que o Renato resolve isso direto com ela); "
                + "nunca passe dados dele (endereço, localização, telefone, senhas, documentos). Se for algo urgente, diga com carinho que já vai avisar o Renato. "
                + "Escreva só o texto da resposta, sem assinatura.";
        String user = "Conversa no WhatsApp com " + nome + " (a mais recente por último):\n" + conv
                + "\nEscreva a próxima resposta do GOAT para " + nome + "."
                + (primeira ? " É a PRIMEIRA mensagem para essa pessoa agora: sua resposta vai aparecer logo depois de \"🤖 GOAT, assistente pessoal do Renato!!\". Cumprimente, diga que o Renato está ausente no momento e pergunte qual é o assunto. Exemplo: \"Oi, Maria! 👋 O Renato está ausente no momento. Qual era o assunto? Posso te ajudar ou deixar um recado pra ele.\"" : "")
                + ("familia".equals(tipo) ? " Essa pessoa é da família do Renato: seja bem carinhoso, próximo e informal." : "amigo".equals(tipo) ? " Essa pessoa é amiga do Renato: seja descontraído, brincalhão e informal, como um parceiro." : "trabalho".equals(tipo) ? " Esse contato é de trabalho: seja cordial, simpático e profissional, sem gírias e sem emoji exagerado." : "")
                + (urgente ? " A mensagem parece urgente: diga que você já avisou o Renato agora mesmo e que ele vai responder assim que puder." : "");
        String g = sp.getString("groq", ""), a = sp.getString("anth", "");
        if (g.isEmpty() && a.isEmpty()) { ultimoErro = "nenhuma chave salva no modo automático"; return null; }
        if (!g.isEmpty()) {
            Set<String> modelos = new LinkedHashSet<>(Arrays.asList(sp.getString("gm", ""), "llama-3.3-70b-versatile", "llama-3.1-8b-instant"));
            for (String m : modelos) {
                if (m.isEmpty()) continue;
                try { String r = limpar(groq(g, m, sys, user)); if (!r.isEmpty()) return r; ultimoErro = "Groq " + m + ": resposta vazia"; } catch (Exception e) { ultimoErro = "Groq " + m + ": " + e.getMessage(); }
            }
        }
        if (!a.isEmpty()) {
            try { String r = limpar(anth(a, sp.getString("am", "claude-haiku-5-5"), sys, user)); if (!r.isEmpty()) return r; } catch (Exception e) { ultimoErro = "Claude: " + e.getMessage(); }
        }
        return null;
    }

    private static String groq(String key, String model, String sys, String user) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", model);
        body.put("temperature", 0.8);
        boolean oss = model.contains("gpt-oss");
        body.put("max_tokens", oss ? 1000 : 320);
        if (oss) body.put("reasoning_effort", "low");
        JSONArray msgs = new JSONArray();
        msgs.put(new JSONObject().put("role", "system").put("content", sys));
        msgs.put(new JSONObject().put("role", "user").put("content", user));
        body.put("messages", msgs);
        JSONObject r = post("https://api.groq.com/openai/v1/chat/completions", body, "Authorization", "Bearer " + key, null, null);
        return r.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content", "");
    }

    private static String anth(String key, String model, String sys, String user) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", model);
        body.put("max_tokens", 250);
        body.put("system", sys);
        body.put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", user)));
        JSONObject r = post("https://api.anthropic.com/v1/messages", body, "x-api-key", key, "anthropic-version", "2023-06-01");
        JSONArray c = r.getJSONArray("content");
        for (int i = 0; i < c.length(); i++) if ("text".equals(c.getJSONObject(i).optString("type"))) return c.getJSONObject(i).optString("text", "");
        return "";
    }

    private static JSONObject post(String url, JSONObject body, String h1, String v1, String h2, String v2) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty(h1, v1);
        if (h2 != null) c.setRequestProperty(h2, v2);
        try (OutputStream os = c.getOutputStream()) { os.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
        int code = c.getResponseCode();
        if (code / 100 != 2) {
            String det = "";
            try (InputStream es = c.getErrorStream()) { if (es != null) { byte[] b = new byte[300]; int n = es.read(b); if (n > 0) det = " " + new String(b, 0, n, StandardCharsets.UTF_8); } } catch (Exception ignored) {}
            c.disconnect(); throw new Exception("http " + code + det);
        }
        try (InputStream is = c.getInputStream()) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            return new JSONObject(bo.toString("UTF-8"));
        } finally { c.disconnect(); }
    }

    private static String limpar(String r) {
        if (r == null) return "";
        r = r.replaceAll("(?s)<think>.*?</think>", "").trim();
        r = r.replaceAll("^(?i)(🤖\\s*)?(soares|goat)[^:]{0,40}:\\s*", "");
        if (r.length() > 1 && r.startsWith("\"") && r.endsWith("\"")) r = r.substring(1, r.length() - 1);
        return cut(r.trim(), 400);
    }

    static final java.util.regex.Pattern URGENTE = java.util.regex.Pattern.compile(
        "\\b(urgente|urgencia|emergencia|socorro|acidente|hospital|ambulancia|samu|bombeiro|policia|me liga|liga pra mim|liga aqui|liga agora|atende o telefone|atende ai|preciso falar com voce agora|morreu|faleceu|infarto|desmaiou|sangrando|perigo|ajuda urgente|ta vivo|ta tudo bem com voce|cade voce)\\b");
    private static final Map<String, Long> ultimoAlerta = new HashMap<>();

    // ---------- agenda: expediente, aprovação e mensagens ao contato ----------
    static JSONObject expediente(SharedPreferences sp) {
        try { return new JSONObject(sp.getString("expediente", "{\"ini\":13,\"fim\":22,\"dias\":[0,1,2,3,4,5,6]}")); }
        catch (Exception e) { return new JSONObject(); }
    }

    static String expTxt(SharedPreferences sp) {
        JSONObject e = expediente(sp);
        String[] nomes = {"domingo", "segunda", "terça", "quarta", "quinta", "sexta", "sábado"};
        JSONArray d = e.optJSONArray("dias");
        StringBuilder sb = new StringBuilder();
        if (d == null || d.length() == 7) sb.append("todos os dias");
        else for (int i = 0; i < d.length(); i++) { if (i > 0) sb.append(", "); sb.append(nomes[d.optInt(i) % 7]); }
        return sb + ", das " + e.optInt("ini", 13) + "h às " + e.optInt("fim", 22) + "h";
    }

    /** Valida e registra. Devolve null se deu certo, ou o texto a mandar para a pessoa se o horário não serve. */
    static String marcar(Context ctx, SharedPreferences sp, String nome, String tag) {
        try {
            String[] p = tag.split("\\|");
            String iso = p[0].trim();
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm", java.util.Locale.ROOT);
            f.setTimeZone(java.util.TimeZone.getDefault());
            long t = f.parse(iso.length() >= 16 ? iso.substring(0, 16) : iso).getTime();
            int min = 60;
            try { if (p.length > 1) min = Math.max(15, Math.min(480, Integer.parseInt(p[1].trim().replaceAll("\\D", "")))); } catch (Exception ignored) {}
            String titulo = p.length > 2 ? p[2].trim() : "Compromisso com " + nome;
            if (!titulo.toLowerCase().contains(nome.toLowerCase().split(" ")[0])) titulo = titulo + " (" + nome + ")";
            // horário de trabalho
            JSONObject ex = expediente(sp);
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.setTimeInMillis(t);
            int dia = c.get(java.util.Calendar.DAY_OF_WEEK) - 1;
            double ini = c.get(java.util.Calendar.HOUR_OF_DAY) + c.get(java.util.Calendar.MINUTE) / 60.0;
            double fim = ini + min / 60.0;
            boolean diaOk = false;
            JSONArray dias = ex.optJSONArray("dias");
            if (dias == null) diaOk = true; else for (int i = 0; i < dias.length(); i++) if (dias.optInt(i) == dia) diaOk = true;
            if (t < System.currentTimeMillis() + 30 * 60_000L)
                return "Esse horário já está muito em cima 😅 Pode ser outro dia ou mais tarde?";
            if (!diaOk || ini < ex.optInt("ini", 13) || fim > ex.optInt("fim", 22))
                return "Esse horário não vai dar 😕 O Renato atende " + expTxt(sp) + ". Qual horário fica bom pra você dentro disso?";
            // choque com compromisso
            JSONArray oc = ocupadoTodos(sp);
            for (int i = 0; i < oc.length(); i++) {
                JSONObject o = oc.getJSONObject(i);
                long a = o.optLong("t"), b = a + o.optInt("min", 60) * 60_000L;
                if (t < b && t + min * 60_000L > a) return "Nesse horário ele já tem um compromisso 😕 Pode ser em outro horário?";
            }
            boolean auto = "auto".equals(sp.getString("agendaModo", "aprovar"));
            long id = System.currentTimeMillis();
            JSONObject o = new JSONObject().put("id", id).put("t", t).put("min", min).put("titulo", titulo).put("nome", nome)
                .put("criado", id).put("status", auto ? "confirmado" : "pendente");
            JSONArray cs = new JSONArray(sp.getString("compromissos", "[]"));
            cs.put(o);
            SharedPreferences.Editor ed = sp.edit().putString("compromissos", podar(cs).toString());
            if (auto) { JSONArray ag = new JSONArray(sp.getString("agenda", "[]")); ag.put(o); ed.putString("agenda", ag.toString()); }
            ed.apply();
            diag(ctx, nome + ": " + (auto ? "marquei " : "pediu ") + titulo + " — " + quando(t) + (auto ? " 📅" : " (esperando sua aprovação)"));
            avisarCompromisso(ctx, o, auto);
            return null;
        } catch (Exception e) { diag(ctx, nome + ": não consegui marcar o compromisso (" + e.getMessage() + ")"); return null; }
    }

    /** Horários ocupados: agenda do app + compromissos pendentes/confirmados do WhatsApp. */
    static JSONArray ocupadoTodos(SharedPreferences sp) {
        JSONArray r = new JSONArray();
        try {
            JSONArray a = new JSONArray(sp.getString("ocupado", "[]"));
            for (int i = 0; i < a.length(); i++) r.put(a.get(i));
            JSONArray cs = new JSONArray(sp.getString("compromissos", "[]"));
            for (int i = 0; i < cs.length(); i++) {
                JSONObject o = cs.getJSONObject(i);
                String st = o.optString("status");
                if ("pendente".equals(st) || "confirmado".equals(st)) r.put(new JSONObject().put("t", o.optLong("t")).put("min", o.optInt("min", 60)));
            }
        } catch (Exception ignored) {}
        return r;
    }

    static JSONArray podar(JSONArray cs) throws Exception {
        JSONArray k = new JSONArray();
        long lim = System.currentTimeMillis() - 7 * 86_400_000L;
        for (int i = 0; i < cs.length(); i++) { JSONObject o = cs.getJSONObject(i); if (o.optLong("t") > lim) k.put(o); }
        return k;
    }

    static String quando(long t) {
        return new java.text.SimpleDateFormat("EEEE, dd/MM 'às' HH:mm", new java.util.Locale("pt", "BR")).format(new java.util.Date(t));
    }

    static void avisarCompromisso(Context ctx, JSONObject o, boolean auto) {
        try {
            long id = o.getLong("id");
            android.app.NotificationManager nm = (android.app.NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new android.app.NotificationChannel("goat_compromissos", "Compromissos do WhatsApp", android.app.NotificationManager.IMPORTANCE_HIGH));
            Intent abrir = ctx.getPackageManager().getLaunchIntentForPackage(ctx.getPackageName());
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(ctx, (int) (id % 100000), abrir,
                android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);
            Notification.Builder nb = new Notification.Builder(ctx, "goat_compromissos")
                .setSmallIcon(ctx.getApplicationInfo().icon)
                .setContentTitle((auto ? "📅 Marquei: " : "📅 Aprovar? ") + o.optString("titulo"))
                .setContentText(quando(o.optLong("t")) + " · pedido de " + o.optString("nome") + " no WhatsApp")
                .setContentIntent(pi).setAutoCancel(true);
            if (!auto) {
                nb.addAction(new Notification.Action.Builder(null, "✅ Confirmar", decisao(ctx, id, true)).build());
                nb.addAction(new Notification.Action.Builder(null, "❌ Recusar", decisao(ctx, id, false)).build());
            }
            nm.notify((int) (id % 100000), nb.build());
        } catch (Exception ignored) {}
    }

    private static android.app.PendingIntent decisao(Context ctx, long id, boolean ok) {
        Intent i = new Intent(ctx, DecisaoReceiver.class);
        i.putExtra("id", id);
        i.putExtra("ok", ok);
        return android.app.PendingIntent.getBroadcast(ctx, (int) (id % 100000) * 2 + (ok ? 1 : 0), i,
            android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Confirmar/recusar um pedido, ou desmarcar (cancelar) um confirmado. Avisa a pessoa no WhatsApp. */
    static String decidir(Context ctx, long id, String acao) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray cs = new JSONArray(sp.getString("compromissos", "[]"));
            JSONObject o = null;
            for (int i = 0; i < cs.length(); i++) if (cs.getJSONObject(i).optLong("id") == id) o = cs.getJSONObject(i);
            if (o == null) return "não encontrado";
            String nome = o.optString("nome"), q = quando(o.optLong("t"));
            SharedPreferences.Editor ed = sp.edit();
            String msg;
            if ("confirmar".equals(acao)) {
                o.put("status", "confirmado");
                JSONArray ag = new JSONArray(sp.getString("agenda", "[]")); ag.put(o); ed.putString("agenda", ag.toString());
                msg = "Boa notícia, " + nome.split(" ")[0] + "! O Renato confirmou: " + q + " ✅ Até lá!";
            } else {
                o.put("status", "recusar".equals(acao) ? "recusado" : "cancelado");
                msg = "recusar".equals(acao)
                    ? "Oi, " + nome.split(" ")[0] + "! O Renato não vai conseguir " + q + " 😕 Quer sugerir outro dia e horário?"
                    : "Oi, " + nome.split(" ")[0] + "! O Renato precisou desmarcar o compromisso de " + q + " 😕 Quer combinar outro horário?";
            }
            ed.putString("compromissos", cs.toString()).apply();
            ((android.app.NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE)).cancel((int) (id % 100000));
            Notification.Action a;
            synchronized (ACOES) { a = ACOES.get(nome); }
            if (a == null) { diag(ctx, nome + ": " + acao + " feito, mas não consegui avisar no WhatsApp (avise você)"); return "sem_whats"; }
            try { enviar(ctx, a, msg + INVIS); }
            catch (Exception e) { diag(ctx, nome + ": " + acao + " feito, mas não consegui avisar no WhatsApp (avise você)"); return "sem_whats"; }
            diag(ctx, nome + ": " + ("confirmar".equals(acao) ? "confirmado ✓ e avisei" : "recusar".equals(acao) ? "recusado e avisei" : "desmarcado e avisei"));
            return "ok";
        } catch (Exception e) { return "erro " + e.getMessage(); }
    }

    static String norm(String t) {
        return java.text.Normalizer.normalize(t == null ? "" : t, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT).trim();
    }

    static String tipoContato(SharedPreferences sp, String nome) {
        try {
            String n = norm(nome);
            JSONArray a = new JSONArray(sp.getString("contatos", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject c = a.getJSONObject(i);
                String cn = norm(c.optString("nome"));
                if (!cn.isEmpty() && (n.equals(cn) || n.startsWith(cn + " ") || cn.startsWith(n + " "))) return c.optString("tipo", "amigo");
            }
        } catch (Exception ignored) {}
        return "";
    }

    static void alertar(Context ctx, String nome, String texto) {
        try {
            long agora = System.currentTimeMillis();
            synchronized (ultimoAlerta) {
                Long ant = ultimoAlerta.get(nome);
                if (ant != null && agora - ant < 5 * 60_000L) return;
                ultimoAlerta.put(nome, agora);
            }
            android.app.NotificationManager nm = (android.app.NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            android.app.NotificationChannel ch = new android.app.NotificationChannel("goat_urgente", "Mensagens urgentes", android.app.NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Avisos do GOAT quando chega mensagem urgente no WhatsApp");
            ch.enableVibration(true);
            ch.setVibrationPattern(new long[]{0, 600, 300, 600, 300, 600});
            ch.setBypassDnd(true);
            ch.setSound(android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM),
                new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ALARM).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            nm.createNotificationChannel(ch);
            Intent abrir = ctx.getPackageManager().getLaunchIntentForPackage("com.whatsapp");
            if (abrir == null) abrir = ctx.getPackageManager().getLaunchIntentForPackage("com.whatsapp.w4b");
            if (abrir == null) abrir = ctx.getPackageManager().getLaunchIntentForPackage(ctx.getPackageName());
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(ctx, nome.hashCode(), abrir,
                android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n = new Notification.Builder(ctx, "goat_urgente")
                .setSmallIcon(ctx.getApplicationInfo().icon)
                .setContentTitle("⚠️ Mensagem urgente de " + nome)
                .setContentText(texto)
                .setStyle(new Notification.BigTextStyle().bigText(texto))
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
            nm.notify(("urg" + nome).hashCode(), n);
            diag(ctx, nome + ": mensagem URGENTE, te avisei ⚠️");
            NotificacoesPlugin p = NotificacoesPlugin.instance;
            if (p != null) p.fireUrgente(nome, texto);
        } catch (Exception e) { diag(ctx, nome + ": não consegui te avisar da urgência (" + e.getMessage() + ")"); }
    }

    private static String s(CharSequence c) { return c == null ? "" : c.toString().trim(); }
    private static String cut(String s, int n) { return s.length() > n ? s.substring(0, n) + "…" : s; }
}
