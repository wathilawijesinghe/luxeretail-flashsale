FROM public.ecr.aws/lambda/java:21
RUN microdnf upgrade --releasever=latest -y && microdnf clean all
COPY target/classes/ ${LAMBDA_TASK_ROOT}/
COPY target/dependency/*.jar ${LAMBDA_TASK_ROOT}/lib/
CMD ["com.amazonaws.serverless.proxy.spring.SpringDelegatingLambdaContainerHandler"]
