package dev.intigam.upmon.automata;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tam (total) deterministik sonlu otomat: M = (Q, Σ, δ, q0, F).
 * Durumlar isimle adreslenir; böylece bir oturumun durumu Redis'te düz metin olarak saklanabilir.
 */
public final class Dfa {

    private static final int K = Symbol.values().length;

    private final List<String> names;
    /** Minimizasyon sonrası bir durumun hangi özgün durumları temsil ettiği. */
    private final List<List<String>> members;
    private final Map<String, Integer> index = new HashMap<>();
    private final int start;
    private final boolean[] accepting;
    private final int[][] delta;

    private Dfa(List<String> names, List<List<String>> members, int start, boolean[] accepting, int[][] delta) {
        this.names = List.copyOf(names);
        this.members = List.copyOf(members);
        this.start = start;
        this.accepting = accepting;
        this.delta = delta;
        for (int i = 0; i < names.size(); i++) {
            index.put(names.get(i), i);
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public String start() {
        return names.get(start);
    }

    public int size() {
        return names.size();
    }

    public List<String> states() {
        return names;
    }

    /** δ(state, symbol) */
    public String step(String state, Symbol symbol) {
        return names.get(delta[idx(state)][symbol.ordinal()]);
    }

    public boolean isAccepting(String state) {
        return accepting[idx(state)];
    }

    /** Tuzak (ölü) durum: kabul etmeyen ve hiçbir sembolle terk edilemeyen durum. */
    public boolean isTrap(String state) {
        int i = idx(state);
        if (accepting[i]) {
            return false;
        }
        for (int target : delta[i]) {
            if (target != i) {
                return false;
            }
        }
        return true;
    }

    /** Kelimeyi çalıştırır; başlangıç durumu dahil ziyaret edilen durumları döner. */
    public List<String> run(List<Symbol> word) {
        List<String> path = new ArrayList<>();
        int state = start;
        path.add(names.get(state));
        for (Symbol symbol : word) {
            state = delta[state][symbol.ordinal()];
            path.add(names.get(state));
        }
        return path;
    }

    public boolean accepts(List<Symbol> word) {
        List<String> path = run(word);
        return isAccepting(path.get(path.size() - 1));
    }

    /**
     * Tablo doldurma (table-filling) yöntemiyle minimizasyon.
     * 1) Erişilemeyen durumlar atılır. 2) Biri kabul eden biri etmeyen çiftler işaretlenir.
     * 3) Bir sembolle işaretli bir çifte giden çiftler de işaretlenir; değişiklik kalmayana kadar tekrarlanır.
     * 4) İşaretlenmeyen çiftler eşdeğerdir ve tek durumda birleştirilir.
     */
    public Dfa minimize() {
        int n = names.size();

        boolean[] reachable = new boolean[n];
        Deque<Integer> stack = new ArrayDeque<>();
        stack.push(start);
        reachable[start] = true;
        while (!stack.isEmpty()) {
            int s = stack.pop();
            for (int target : delta[s]) {
                if (!reachable[target]) {
                    reachable[target] = true;
                    stack.push(target);
                }
            }
        }

        boolean[][] distinct = new boolean[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                distinct[i][j] = accepting[i] != accepting[j];
            }
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int i = 0; i < n; i++) {
                for (int j = i + 1; j < n; j++) {
                    if (distinct[i][j]) {
                        continue;
                    }
                    for (int a = 0; a < K; a++) {
                        int p = delta[i][a];
                        int q = delta[j][a];
                        if (p != q && distinct[Math.min(p, q)][Math.max(p, q)]) {
                            distinct[i][j] = true;
                            changed = true;
                            break;
                        }
                    }
                }
            }
        }

        int[] block = new int[n];
        Arrays.fill(block, -1);
        List<List<Integer>> blocks = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (!reachable[i] || block[i] >= 0) {
                continue;
            }
            List<Integer> current = new ArrayList<>();
            for (int j = i; j < n; j++) {
                if (reachable[j] && block[j] < 0 && (j == i || !distinct[i][j])) {
                    block[j] = blocks.size();
                    current.add(j);
                }
            }
            blocks.add(current);
        }

        int m = blocks.size();
        List<String> newNames = new ArrayList<>();
        List<List<String>> newMembers = new ArrayList<>();
        boolean[] newAccepting = new boolean[m];
        int[][] newDelta = new int[m][K];
        for (int b = 0; b < m; b++) {
            List<String> merged = new ArrayList<>();
            for (int s : blocks.get(b)) {
                merged.addAll(members.get(s));
            }
            newNames.add(String.join("+", merged));
            newMembers.add(merged);
            int representative = blocks.get(b).get(0);
            newAccepting[b] = accepting[representative];
            for (int a = 0; a < K; a++) {
                newDelta[b][a] = block[delta[representative][a]];
            }
        }
        return new Dfa(newNames, newMembers, block[start], newAccepting, newDelta);
    }

    /** Arayüzün diyagramı çizebilmesi için JSON'a uygun betimleme. */
    public Map<String, Object> describe() {
        List<Map<String, Object>> states = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            Map<String, Object> state = new LinkedHashMap<>();
            state.put("name", names.get(i));
            state.put("members", members.get(i));
            state.put("start", i == start);
            state.put("accepting", accepting[i]);
            state.put("trap", isTrap(names.get(i)));
            states.add(state);
        }
        Map<String, List<String>> grouped = new LinkedHashMap<>();
        for (int i = 0; i < names.size(); i++) {
            for (Symbol symbol : Symbol.values()) {
                String key = names.get(i) + ">" + names.get(delta[i][symbol.ordinal()]);
                grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(symbol.token());
            }
        }
        List<Map<String, Object>> transitions = new ArrayList<>();
        grouped.forEach((key, symbols) -> {
            String[] ends = key.split(">");
            Map<String, Object> transition = new LinkedHashMap<>();
            transition.put("from", ends[0]);
            transition.put("to", ends[1]);
            transition.put("symbols", symbols);
            transitions.add(transition);
        });
        List<String> alphabet = new ArrayList<>();
        for (Symbol symbol : Symbol.values()) {
            alphabet.add(symbol.token());
        }
        Map<String, Object> description = new LinkedHashMap<>();
        description.put("alphabet", alphabet);
        description.put("start", start());
        description.put("states", states);
        description.put("transitions", transitions);
        return description;
    }

    private int idx(String state) {
        Integer i = index.get(state);
        if (i == null) {
            throw new IllegalArgumentException("Bilinmeyen durum: " + state);
        }
        return i;
    }

    public static final class Builder {
        private final List<String> names = new ArrayList<>();
        private final Map<String, Map<Symbol, String>> transitions = new LinkedHashMap<>();
        private final List<String> accepting = new ArrayList<>();
        private String start;
        private String fallback;

        public Builder states(String... stateNames) {
            for (String name : stateNames) {
                names.add(name);
                transitions.put(name, new HashMap<>());
            }
            return this;
        }

        public Builder start(String name) {
            this.start = name;
            return this;
        }

        public Builder accept(String... stateNames) {
            accepting.addAll(Arrays.asList(stateNames));
            return this;
        }

        public Builder on(String from, Symbol symbol, String to) {
            transitions.get(from).put(symbol, to);
            return this;
        }

        /** Tanımlanmamış bütün geçişler bu duruma gider; δ böylece tam fonksiyon olur. */
        public Builder otherwise(String trap) {
            this.fallback = trap;
            return this;
        }

        public Dfa build() {
            int n = names.size();
            int[][] delta = new int[n][K];
            boolean[] accept = new boolean[n];
            List<List<String>> members = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                String name = names.get(i);
                members.add(List.of(name));
                accept[i] = accepting.contains(name);
                for (Symbol symbol : Symbol.values()) {
                    String target = transitions.get(name).getOrDefault(symbol, fallback);
                    int t = names.indexOf(target);
                    if (t < 0) {
                        throw new IllegalStateException("δ(" + name + ", " + symbol.token() + ") tanımsız");
                    }
                    delta[i][symbol.ordinal()] = t;
                }
            }
            int s = names.indexOf(start);
            if (s < 0) {
                throw new IllegalStateException("Başlangıç durumu tanımsız");
            }
            return new Dfa(names, members, s, accept, delta);
        }
    }
}
