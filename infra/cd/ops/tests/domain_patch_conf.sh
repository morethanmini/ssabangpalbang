#!/usr/bin/env bash
# Test fixture: patch_conf of the INF-003 admin script as reviewed on 2026-10-27
# (/home/sangmin-f104/130-apply-ssabangpalbang-kr.sh, sha256 8131123b...), code lines unchanged,
# Korean comments replaced. Used by stub_test.sh for step domainapply.
set -Eeuo pipefail
CONF=${CONF:-/etc/nginx/sites-available/ssabangpalbang-f104}
NEW_DOMAIN=ssabangpalbang.kr
OLD_DOMAIN=k15f104.p.ssafy.io
patch_conf() {
    local conf=$1 snippet
    sed -i "s/server_name ${OLD_DOMAIN};/server_name ${OLD_DOMAIN} ${NEW_DOMAIN};/" "$conf"
    snippet=$(mktemp)
    cat > "$snippet" <<'NGINX'
    # S15P31F104-130 app link public paths (same as infra/nginx/ssabangpalbang.conf)
    location = /.well-known/assetlinks.json {
        root /var/www/ssabangpalbang/app-link-assets/current;
        try_files $uri =404;
        default_type application/json;
        access_log off;
        add_header Cache-Control "public, max-age=300, must-revalidate";
        add_header X-Content-Type-Options "nosniff";
        limit_except GET HEAD {
            deny all;
        }
    }

    location = /share/report-card.png {
        root /var/www/ssabangpalbang/app-link-assets/current;
        try_files $uri =404;
        default_type image/png;
        access_log off;
        add_header Cache-Control "public, max-age=86400";
        add_header X-Content-Type-Options "nosniff";
        limit_except GET HEAD {
            deny all;
        }
    }

    location = /share/report.webmanifest {
        root /var/www/ssabangpalbang/app-link-assets/current;
        try_files $uri =404;
        default_type application/manifest+json;
        access_log off;
        add_header Cache-Control "public, max-age=300, must-revalidate";
        add_header X-Content-Type-Options "nosniff";
        limit_except GET HEAD {
            deny all;
        }
    }

    location = /share/report-open.js {
        root /var/www/ssabangpalbang/app-link-assets/current;
        try_files $uri =404;
        default_type application/javascript;
        access_log off;
        add_header Cache-Control "public, max-age=300, must-revalidate";
        add_header X-Content-Type-Options "nosniff";
        limit_except GET HEAD {
            deny all;
        }
    }

    location ~ ^/open/report/(?<report_id>[1-9][0-9]*)$ {
        if ($request_uri !~ "^/open/report/(?:[1-9]|[1-9][0-9]{1,14}|[1-8][0-9]{15}|900[0-6][0-9]{12}|90070[0-9]{11}|90071[0-8][0-9]{10}|900719[0-8][0-9]{9}|9007199[01][0-9]{8}|90071992[0-4][0-9]{7}|900719925[0-3][0-9]{6}|9007199254[0-6][0-9]{5}|90071992547[0-3][0-9]{4}|9007199254740[0-8][0-9]{2}|90071992547409[0-8][0-9]|900719925474099[01])(?:\?.*)?$") {
            return 404;
        }

        if ($request_method !~ ^(GET|HEAD)$) {
            return 405;
        }

        add_header Cache-Control "no-store";
        return 302 https://ssabangpalbang.kr/report/$report_id?install=1;
    }

NGINX
    # insert once before the first "location / {" of the 443 block
    awk -v snip="$snippet" '
        !done && /^    location \/ \{$/ { while ((getline line < snip) > 0) print line; done=1 }
        { print }
        END { if (!done) exit 3 }
    ' "$conf" > "$conf.new"
    mv "$conf.new" "$conf"
    rm -f "$snippet"
}
[ "${PATCH_ONLY:-}" = 1 ] && { patch_conf "$CONF"; exit 0; }
