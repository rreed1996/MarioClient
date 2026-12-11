/* Market website: reads the stands table with the read-only key and lists the offers. */
var Market = (function() {
    var cfg = window.MARKET || {};

    function esc(s) {
        return String(s == null ? "" : s).replace(/[&<>"']/g, function(c) {
            return {"&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"}[c];
        });
    }

    function when(t) {
        if(!t) return "";
        var d = new Date(t);
        if(isNaN(d)) return "";
        var s = (Date.now() - d.getTime()) / 1000;
        if(s < 3600) return Math.max(1, Math.round(s / 60)) + " min ago";
        if(s < 86400 * 2) return Math.round(s / 3600) + " h ago";
        return d.toLocaleDateString();
    }

    function load() {
        if(!cfg.url || !cfg.key)
            return Promise.reject(new Error("The site isn't set up yet: config.js needs the database URL and its publishable key."));
        return fetch(cfg.url.replace(/\/+$/, "") + "/rest/v1/stands?select=*", {
            headers: {apikey: cfg.key, Authorization: "Bearer " + cfg.key}
        }).then(function(r) {
            if(!r.ok) throw new Error("The database said " + r.status);
            return r.json();
        });
    }

    /* Stat lines in plain words; lines with nothing to show a buyer are left out. */
    function stats(lines) {
        var out = [];
        (lines || []).forEach(function(l) {
            var p = String(l).split(" ");
            var k = p[0].replace(/^.*\//, "");
            if(k === "armor" && p.length >= 3) out.push("Armour " + p[1] + " / " + p[2]);
            else if(k === "wear" && p.length >= 3) out.push("Wear " + p[1] + " / " + p[2]);
            else if(k === "attrmod") {
                var a = [];
                for(var i = 1; i + 1 < p.length; i += 2) {
                    var v = parseInt(p[i + 1], 10);
                    a.push((v > 0 ? "+" : "") + p[i + 1] + " " + p[i]);
                }
                if(a.length) out.push(a.join(", "));
            }
            else if(k === "amount" && p.length >= 2) {}
        });
        return out;
    }

    function price(s) {
        if(!s.price) return "";
        var t = esc(s.pnum) + " " + esc(s.price);
        if(s.pmint) t += ' <span class="mint">(' + esc(String(s.pmint).replace(/^"|"$/g, "")) + ")</span>";
        t += (s.pq > 0) ? ' <span class="mint">q' + esc(s.pq) + "+</span>" : ' <span class="mint">any q</span>';
        return t;
    }

    function offers() {
        var st = document.getElementById("status"), body = document.getElementById("rows");
        var all = [];
        load().then(function(stands) {
            var markets = {};
            stands.forEach(function(sd) {
                markets[sd.market] = true;
                (sd.slots || []).forEach(function(s) {
                    if(!s.name && !s.soldout) return;
                    all.push({stand: sd, slot: s});
                });
            });
            var sel = document.getElementById("f-market");
            Object.keys(markets).sort().forEach(function(m) {
                var o = document.createElement("option");
                o.value = m; o.textContent = m;
                sel.appendChild(o);
            });
            render();
            ["f-item", "f-pay", "f-q", "f-market", "f-out"].forEach(function(id) {
                document.getElementById(id).addEventListener("input", render);
                document.getElementById(id).addEventListener("change", render);
            });
        }).catch(function(e) { st.textContent = e.message; });

        function render() {
            var iq = document.getElementById("f-item").value.trim().toLowerCase();
            var pq = document.getElementById("f-pay").value.trim().toLowerCase();
            var mq = parseFloat(document.getElementById("f-q").value);
            var mk = document.getElementById("f-market").value;
            var showout = document.getElementById("f-out").checked;
            var rows = all.filter(function(o) {
                var s = o.slot;
                if(mk && o.stand.market !== mk) return false;
                if(!showout && s.soldout) return false;
                var hay = ((s.name || "") + " " + (s.lines || []).join(" ") + " " + (s.res || "")).toLowerCase();
                if(iq && hay.indexOf(iq) < 0) return false;
                var pay = ((s.price || "") + " " + (s.pmint || "") + " " + (s.pres || "")).toLowerCase();
                if(pq && pay.indexOf(pq) < 0) return false;
                if(!isNaN(mq) && !(s.q >= mq)) return false;
                return true;
            });
            rows.sort(function(a, b) {
                var ao = a.slot.soldout ? 1 : 0, bo = b.slot.soldout ? 1 : 0;
                if(ao !== bo) return ao - bo;
                return (a.slot.pnum || 0) - (b.slot.pnum || 0);
            });
            st.textContent = rows.length + " offer" + (rows.length === 1 ? "" : "s");
            body.innerHTML = rows.map(function(o) {
                var s = o.slot, sd = o.stand, h = "";
                var name = s.name || "Sold-out slot";
                h += '<tr class="' + (s.soldout ? "soldout" : "") + '"><td><span class="item">' + esc(name) + "</span>";
                (s.lines || []).forEach(function(l) { if(l !== s.name) h += ' <span class="written">"' + esc(l) + '"</span>'; });
                if(s.soldout) h += '<span class="tag out">Sold out</span>';
                if(sd.unreachable) h += '<span class="tag unreach">Not reached</span>';
                var sl = stats(s.stats);
                if(sl.length) h += '<div class="stats">' + esc(sl.join(" · ")) + "</div>";
                if(s.soldout && s.instock) h += '<div class="stats">Last in stock ' + esc(when(s.instock)) + "</div>";
                if(sd.unreachable) h += '<div class="note">Not able to reach for updated information</div>';
                h += "</td>";
                h += '<td class="num">' + (s.q != null ? esc(Math.round(s.q)) : "") + "</td>";
                h += '<td class="num">' + (s.soldout ? "0" : esc(s.left)) + "</td>";
                h += "<td>" + price(s) + "</td>";
                h += '<td class="market hide-sm">' + esc(sd.market) + "</td>";
                h += '<td class="market hide-sm">' + esc(when(sd.read_at)) + "</td></tr>";
                return h;
            }).join("");
        }
    }

    function unreachable() {
        var st = document.getElementById("status"), body = document.getElementById("rows");
        load().then(function(stands) {
            var l = stands.filter(function(s) { return s.unreachable; });
            st.textContent = l.length ? (l.length + " stand" + (l.length === 1 ? "" : "s")) : "Every stand could be reached on the last visits.";
            body.innerHTML = l.map(function(s) {
                var n = (s.slots || []).filter(function(x) { return x.name; }).length;
                return "<tr><td>" + esc(s.market) + "</td><td>" + esc(s.loc) + '</td><td class="num">' + n + "</td><td>" + esc(when(s.read_at)) + "</td></tr>";
            }).join("");
        }).catch(function(e) { st.textContent = e.message; });
    }

    return {offers: offers, unreachable: unreachable};
})();
