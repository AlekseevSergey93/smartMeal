FROM nginx:stable-alpine
COPY deploy/nginx.conf /etc/nginx/nginx.conf
COPY web/dist/ /srv/web/
COPY web/dist-ssg/generate.cjs /opt/generate.cjs
USER 101:101
ENTRYPOINT ["nginx", "-g", "daemon off;"]
